package com.guilhermebraga.agendamento_api.security;

import jakarta.servlet.http.HttpSession;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Proteção contra robôs para um formulário público, sem serviço externo (sem CAPTCHA, sem chave e
 * sem enviar nada para outro site). São duas armadilhas:
 * <ul>
 *   <li><b>Campo-isca:</b> um campo que a pessoa não vê (fora da tela, sem foco pelo Tab e fora do
 *       leitor de tela). Robô simples preenche todos os campos do formulário: veio preenchido, é robô.</li>
 *   <li><b>Tempo mínimo:</b> abrir o formulário grava a hora na sessão. Envio antes do tempo mínimo,
 *       ou sem ter aberto o formulário, é de robô: uma pessoa leva mais que alguns segundos para
 *       preencher.</li>
 * </ul>
 * A tela mostra a mesma mensagem nas duas armadilhas, para o robô não descobrir qual o pegou; o
 * {@link Motivo} vai só para o log.
 * <p>
 * Para usar em outro formulário: um bean com outro nome de formulário ({@code ArmadilhaDeRobosConfig}),
 * {@link #formularioAberto} no GET da página, {@link #recusa} no POST e o campo-isca no template
 * (ver {@code portal/cadastro.html}).
 * <p>
 * Limites conhecidos: não segura um robô feito sob medida para o site (que espera o tempo mínimo e
 * deixa o campo vazio); e o tempo conta por sessão, então quem guarda o cookie espera uma vez só e os
 * envios seguintes da mesma sessão não esperam de novo. Contra esses continua valendo o limite de
 * tentativas por IP.
 */
public final class ArmadilhaDeRobos {

    /** Por que o envio foi recusado. Vai para o log; a tela mostra a mesma mensagem para todos. */
    public enum Motivo {
        CAMPO_ISCA_PREENCHIDO("campo-isca preenchido"),
        FORMULARIO_NAO_ABERTO("envio sem abrir o formulário antes"),
        RAPIDO_DEMAIS("envio antes do tempo mínimo");

        private final String descricao;

        Motivo(String descricao) {
            this.descricao = descricao;
        }

        public String descricao() {
            return descricao;
        }
    }

    private static final Duration TEMPO_MINIMO_MENOR = Duration.ofSeconds(1);
    private static final Duration TEMPO_MINIMO_MAIOR = Duration.ofMinutes(1);

    private final String atributoDaSessao;
    private final Duration tempoMinimo;
    private final Clock relogio;

    /**
     * @param formulario  nome do formulário, que forma o atributo da sessão ({@link #atributoDaSessao})
     * @param propriedade propriedade de onde veio o tempo mínimo, para a mensagem de erro ao subir
     * @param tempoMinimo 0 desliga só a conferência do tempo (o campo-isca e a abertura do formulário
     *                    continuam valendo); senão, de 1 s a 1 min
     */
    public ArmadilhaDeRobos(String formulario, String propriedade, Duration tempoMinimo, Clock relogio) {
        // Número sem unidade vira milissegundos ("3" = 3 ms, na prática sem conferência) e "3m" no
        // lugar de "3s" barraria quem preenche em menos de 3 minutos: os dois impedem a aplicação de subir
        boolean valido = tempoMinimo.isZero()
                || (tempoMinimo.compareTo(TEMPO_MINIMO_MENOR) >= 0 && tempoMinimo.compareTo(TEMPO_MINIMO_MAIOR) <= 0);
        if (!valido) {
            throw new IllegalStateException(propriedade + " (" + tempoMinimo + ") precisa ser 0 (desliga a "
                    + "conferência do tempo) ou ficar entre 1 segundo e 1 minuto. Informe a unidade, ex.: 3s.");
        }
        this.atributoDaSessao = atributoDaSessao(formulario);
        this.tempoMinimo = tempoMinimo;
        this.relogio = relogio;
    }

    /** Tempo mínimo entre abrir o formulário e enviar (0: conferência do tempo desligada). */
    public Duration tempoMinimo() {
        return tempoMinimo;
    }

    /** Atributo da sessão com a hora em que o formulário foi aberto. */
    public static String atributoDaSessao(String formulario) {
        return "armadilhaDeRobos." + formulario + ".abertoEm";
    }

    /** O formulário foi mostrado: o tempo mínimo conta a partir de agora. */
    public void formularioAberto(HttpSession sessao) {
        sessao.setAttribute(atributoDaSessao, relogio.instant());
    }

    /**
     * Confere o envio. Vazio: passou nas armadilhas. Com motivo: recuse o envio.
     *
     * @param campoIsca valor do campo-isca enviado (null se não veio)
     */
    public Optional<Motivo> recusa(HttpSession sessao, String campoIsca) {
        if (campoIsca != null && !campoIsca.isEmpty()) {
            return Optional.of(Motivo.CAMPO_ISCA_PREENCHIDO);
        }
        if (!(sessao.getAttribute(atributoDaSessao) instanceof Instant abertoEm)) {
            return Optional.of(Motivo.FORMULARIO_NAO_ABERTO);
        }
        if (Duration.between(abertoEm, relogio.instant()).compareTo(tempoMinimo) < 0) {
            return Optional.of(Motivo.RAPIDO_DEMAIS);
        }
        return Optional.empty();
    }

    /** Envio aceito: a hora sai da sessão. */
    public void concluido(HttpSession sessao) {
        sessao.removeAttribute(atributoDaSessao);
    }
}
