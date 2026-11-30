package com.guilhermebraga.agendamento_api.security;

import com.guilhermebraga.agendamento_api.security.LimiteDeTentativas.Regra;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("LimiteDeTentativas — contador por chave numa janela de tempo")
class LimiteDeTentativasTest {

    /** Relógio que o teste adianta à mão. */
    private static final class Relogio extends Clock {
        private Instant agora = Instant.parse("2026-11-30T10:00:00Z");

        void avancar(Duration d) {
            agora = agora.plus(d);
        }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return agora; }
    }

    private final Relogio relogio = new Relogio();

    private LimiteDeTentativas limite(int maximo, Duration janela, int maxChaves) {
        return new LimiteDeTentativas("teste", new Regra(maximo, janela), maxChaves, true, relogio);
    }

    @Test
    @DisplayName("aceita até o máximo na janela e recusa a seguinte, dizendo quanto falta")
    void bloqueiaDepoisDoMaximo() {
        LimiteDeTentativas limite = limite(3, Duration.ofMinutes(15), 100);
        for (int i = 0; i < 3; i++) {
            assertThat(limite.tentar("1.1.1.1")).isEmpty();
        }
        relogio.avancar(Duration.ofMinutes(5));
        assertThat(limite.tentar("1.1.1.1")).contains(Duration.ofMinutes(10));
        assertThat(limite.tentar("1.1.1.1")).as("recusas não estendem a janela").contains(Duration.ofMinutes(10));
    }

    @Test
    @DisplayName("libera quando a janela acaba, com contagem nova")
    void liberaDepoisDaJanela() {
        LimiteDeTentativas limite = limite(2, Duration.ofMinutes(15), 100);
        limite.tentar("a");
        limite.tentar("a");
        relogio.avancar(Duration.ofMinutes(15).minusSeconds(1));
        assertThat(limite.tentar("a")).isPresent();

        relogio.avancar(Duration.ofSeconds(1));
        assertThat(limite.tentar("a")).isEmpty();
        assertThat(limite.tentar("a")).isEmpty();
        assertThat(limite.tentar("a")).isPresent();
    }

    @Test
    @DisplayName("chaves diferentes contam separado")
    void chavesIndependentes() {
        LimiteDeTentativas limite = limite(1, Duration.ofMinutes(15), 100);
        assertThat(limite.tentar("a")).isEmpty();
        assertThat(limite.tentar("a")).isPresent();
        assertThat(limite.tentar("b")).isEmpty();
    }

    @Test
    @DisplayName("devolver desconta uma tentativa; limpar zera; nenhum dos dois falha em chave desconhecida")
    void devolverELimpar() {
        LimiteDeTentativas limite = limite(2, Duration.ofMinutes(15), 100);
        limite.tentar("a");
        limite.tentar("a");
        limite.devolver("a");
        assertThat(limite.tentar("a")).isEmpty();
        assertThat(limite.tentar("a")).isPresent();

        limite.limpar("a");
        assertThat(limite.tentar("a")).isEmpty();

        limite.devolver("desconhecida");
        limite.limpar("desconhecida");
        assertThat(limite.chavesGuardadas()).isEqualTo(1);
    }

    @Test
    @DisplayName("memória com teto: tira as janelas vencidas e, se precisar, a mais antiga")
    void tetoDeChaves() {
        LimiteDeTentativas limite = limite(1, Duration.ofMinutes(15), 3);
        limite.tentar("velha");
        relogio.avancar(Duration.ofMinutes(1));
        limite.tentar("b");
        limite.tentar("c");
        limite.tentar("d"); // cheio, nada vencido: sai a mais antiga ("velha")
        assertThat(limite.chavesGuardadas()).isEqualTo(3);
        assertThat(limite.tentar("velha")).as("perdeu o histórico, começa de novo").isEmpty();
        assertThat(limite.tentar("c")).as("as recentes continuam contadas").isPresent();

        relogio.avancar(Duration.ofMinutes(20));
        limite.tentar("e"); // todas vencidas: saem todas
        assertThat(limite.chavesGuardadas()).isEqualTo(1);
    }

    @Test
    @DisplayName("enxurrada de chaves novas não apaga o contador de quem já está perto do limite")
    void enxurradaNaoApagaContadorCheio() {
        LimiteDeTentativas limite = limite(3, Duration.ofMinutes(15), 3);
        limite.tentar("vitima");
        limite.tentar("vitima");
        limite.tentar("vitima");
        relogio.avancar(Duration.ofMinutes(1));
        for (int i = 0; i < 100; i++) {
            limite.tentar("robo" + i); // uma tentativa cada: são elas que saem
        }
        assertThat(limite.tentar("vitima")).as("continua bloqueada").isPresent();
    }

    @Test
    @DisplayName("Regra.ler aceita tentativas/janela com s, m, h e d")
    void lerRegra() {
        assertThat(Regra.ler("p", "10/15m")).isEqualTo(new Regra(10, Duration.ofMinutes(15)));
        assertThat(Regra.ler("p", " 20 / 1h ")).isEqualTo(new Regra(20, Duration.ofHours(1)));
        assertThat(Regra.ler("p", "5/30s")).isEqualTo(new Regra(5, Duration.ofSeconds(30)));
        assertThat(Regra.ler("p", "3/2d")).isEqualTo(new Regra(3, Duration.ofDays(2)));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"10", "10/15", "10/15x", "0/15m", "10/0m", "10/31d", "-1/15m", "abc", "10/15m/2"})
    @DisplayName("Regra.ler recusa formato ou valor inválido com mensagem que cita a propriedade")
    void regraInvalida(String valor) {
        assertThatThrownBy(() -> Regra.ler("agendamento.limite.login-ip", valor))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("agendamento.limite.login-ip");
    }
}
