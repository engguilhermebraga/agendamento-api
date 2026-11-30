package com.guilhermebraga.agendamento_api.security;

import lombok.extern.slf4j.Slf4j;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Contador de tentativas por chave (IP, e-mail) numa janela fixa de tempo, guardado em memória.
 * <p>
 * A primeira tentativa abre a janela; dentro dela cabem {@code maximo} tentativas, e a seguinte é
 * recusada até a janela acabar. Serve para uma instância só da aplicação: reiniciar zera os
 * contadores, e várias instâncias contariam cada uma por si (aí o caminho é guardar no Redis).
 * <p>
 * A memória tem teto: com {@code maxChaves} chaves guardadas, as janelas vencidas saem e, se ainda
 * faltar espaço, sai a que tem menos tentativas (a mais antiga, no empate). Assim um ataque com
 * milhões de chaves novas (uma tentativa cada) não derruba a aplicação nem apaga o contador de quem
 * já está perto do limite.
 */
@Slf4j
public class LimiteDeTentativas {

    private final String nome;
    private final int maximo;
    private final Duration janela;
    private final int maxChaves;
    private final boolean chaveNoLog;
    private final Clock relogio;
    private final Map<String, Janela> janelas = new HashMap<>();

    private static final class Janela {
        private final Instant inicio;
        private int tentativas;
        private boolean avisada;

        private Janela(Instant inicio) {
            this.inicio = inicio;
        }
    }

    /**
     * @param nome       nome do limite, para o log (ex.: "login por IP")
     * @param chaveNoLog se a chave pode aparecer no log (IP sim; e-mail não, por ser dado pessoal)
     */
    public LimiteDeTentativas(String nome, Regra regra, int maxChaves, boolean chaveNoLog, Clock relogio) {
        if (maxChaves < 1) {
            throw new IllegalArgumentException("maxChaves precisa ser pelo menos 1");
        }
        this.nome = nome;
        this.maximo = regra.maximo();
        this.janela = regra.janela();
        this.maxChaves = maxChaves;
        this.chaveNoLog = chaveNoLog;
        this.relogio = relogio;
    }

    /**
     * Registra uma tentativa, se ainda couber na janela.
     *
     * @return vazio se a tentativa foi aceita (e contada); senão, quanto falta para liberar
     */
    public synchronized Optional<Duration> tentar(String chave) {
        Instant agora = relogio.instant();
        Janela atual = janelas.get(chave);
        if (atual == null || vencida(atual, agora)) {
            abrirEspaco(agora);
            atual = new Janela(agora);
            janelas.put(chave, atual);
        }
        if (atual.tentativas >= maximo) {
            if (!atual.avisada) {
                atual.avisada = true;
                log.warn("Limite de tentativas atingido ({}: {} em {}) para {}", nome, maximo, janela,
                        chaveNoLog ? chave : "uma chave omitida do log");
            }
            return Optional.of(Duration.between(agora, atual.inicio.plus(janela)));
        }
        atual.tentativas++;
        return Optional.empty();
    }

    /** Desconta uma tentativa aceita que não deve contar (ex.: login com a senha certa). */
    public synchronized void devolver(String chave) {
        Janela atual = janelas.get(chave);
        if (atual != null && atual.tentativas > 0) {
            atual.tentativas--;
        }
    }

    /** Tentativas contadas na janela atual da chave (0 se não há janela aberta). */
    public synchronized int tentativas(String chave) {
        Janela atual = janelas.get(chave);
        return atual == null || vencida(atual, relogio.instant()) ? 0 : atual.tentativas;
    }

    /** Zera o contador da chave. */
    public synchronized void limpar(String chave) {
        janelas.remove(chave);
    }

    synchronized int chavesGuardadas() {
        return janelas.size();
    }

    private boolean vencida(Janela j, Instant agora) {
        return !agora.isBefore(j.inicio.plus(janela));
    }

    private void abrirEspaco(Instant agora) {
        if (janelas.size() < maxChaves) {
            return;
        }
        janelas.values().removeIf(j -> vencida(j, agora));
        if (janelas.size() >= maxChaves) {
            janelas.entrySet().stream()
                    .min(Comparator.<Map.Entry<String, Janela>>comparingInt(e -> e.getValue().tentativas)
                            .thenComparing(e -> e.getValue().inicio))
                    .map(Map.Entry::getKey)
                    .ifPresent(janelas::remove);
        }
    }

    /**
     * Regra de um limite: {@code maximo} tentativas a cada {@code janela}.
     * Escrita como {@code 10/15m} (unidades: s, m, h, d).
     */
    public record Regra(int maximo, Duration janela) {

        private static final Duration JANELA_MAXIMA = Duration.ofDays(30);
        private static final Pattern FORMATO =
                Pattern.compile("\\s*(\\d{1,9})\\s*/\\s*(\\d{1,9})\\s*([smhd])\\s*");

        public Regra {
            if (maximo < 1 || janela == null || janela.compareTo(Duration.ofSeconds(1)) < 0
                    || janela.compareTo(JANELA_MAXIMA) > 0) {
                throw new IllegalArgumentException("a regra precisa de pelo menos 1 tentativa e janela entre 1s e 30d");
            }
        }

        /** Lê "10/15m"; formato inválido impede a aplicação de subir, com o nome da propriedade. */
        public static Regra ler(String propriedade, String valor) {
            Matcher m = valor == null ? null : FORMATO.matcher(valor);
            if (m == null || !m.matches()) {
                throw new IllegalStateException(propriedade + ": valor inválido \"" + valor
                        + "\". Use tentativas/janela, ex.: 10/15m (unidades: s, m, h, d).");
            }
            long quantidade = Long.parseLong(m.group(2));
            Duration janela = switch (m.group(3)) {
                case "s" -> Duration.ofSeconds(quantidade);
                case "m" -> Duration.ofMinutes(quantidade);
                case "h" -> Duration.ofHours(quantidade);
                default -> Duration.ofDays(quantidade);
            };
            try {
                return new Regra(Integer.parseInt(m.group(1)), janela);
            } catch (IllegalArgumentException e) {
                throw new IllegalStateException(propriedade + ": valor inválido \"" + valor + "\": " + e.getMessage() + ".");
            }
        }
    }
}
