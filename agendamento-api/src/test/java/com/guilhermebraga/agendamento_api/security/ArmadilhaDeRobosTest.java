package com.guilhermebraga.agendamento_api.security;

import com.guilhermebraga.agendamento_api.security.ArmadilhaDeRobos.Motivo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpSession;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("ArmadilhaDeRobos — campo-isca e tempo mínimo de um formulário público")
class ArmadilhaDeRobosTest {

    /** Relógio que o teste adianta à mão. */
    private static final class Relogio extends Clock {
        private Instant agora = Instant.parse("2026-12-05T10:00:00Z");

        void avancar(Duration d) {
            agora = agora.plus(d);
        }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return agora; }
    }

    private final Relogio relogio = new Relogio();
    private final MockHttpSession sessao = new MockHttpSession();

    private ArmadilhaDeRobos armadilha(Duration tempoMinimo) {
        return new ArmadilhaDeRobos("teste", "agendamento.teste.tempo-minimo", tempoMinimo, relogio);
    }

    @Test
    @DisplayName("formulário aberto, campo-isca vazio e tempo mínimo cumprido: passa")
    void pessoaPassa() {
        ArmadilhaDeRobos armadilha = armadilha(Duration.ofSeconds(3));
        armadilha.formularioAberto(sessao);
        relogio.avancar(Duration.ofSeconds(20));

        assertThat(armadilha.recusa(sessao, "")).isEmpty();
        assertThat(armadilha.recusa(sessao, null)).as("campo-isca ausente conta como vazio").isEmpty();
    }

    @ParameterizedTest(name = "\"{0}\"")
    @ValueSource(strings = {"https://spam.example", "x", " "})
    @DisplayName("campo-isca com qualquer conteúdo é recusado, mesmo com o tempo cumprido")
    void campoIscaPreenchido(String valor) {
        ArmadilhaDeRobos armadilha = armadilha(Duration.ofSeconds(3));
        armadilha.formularioAberto(sessao);
        relogio.avancar(Duration.ofMinutes(1));

        assertThat(armadilha.recusa(sessao, valor)).contains(Motivo.CAMPO_ISCA_PREENCHIDO);
    }

    @Test
    @DisplayName("envio sem ter aberto o formulário nesta sessão é recusado")
    void semAbrirOFormulario() {
        assertThat(armadilha(Duration.ofSeconds(3)).recusa(sessao, "")).contains(Motivo.FORMULARIO_NAO_ABERTO);
    }

    @Test
    @DisplayName("antes do tempo mínimo é recusado; a partir dele, passa")
    void tempoMinimo() {
        ArmadilhaDeRobos armadilha = armadilha(Duration.ofSeconds(3));
        armadilha.formularioAberto(sessao);

        assertThat(armadilha.recusa(sessao, "")).contains(Motivo.RAPIDO_DEMAIS);
        relogio.avancar(Duration.ofMillis(2999));
        assertThat(armadilha.recusa(sessao, "")).contains(Motivo.RAPIDO_DEMAIS);
        relogio.avancar(Duration.ofMillis(1));
        assertThat(armadilha.recusa(sessao, "")).isEmpty();
    }

    @Test
    @DisplayName("abrir o formulário de novo recomeça o tempo")
    void reabrirRecomecaOTempo() {
        ArmadilhaDeRobos armadilha = armadilha(Duration.ofSeconds(3));
        armadilha.formularioAberto(sessao);
        relogio.avancar(Duration.ofSeconds(10));
        armadilha.formularioAberto(sessao);
        relogio.avancar(Duration.ofSeconds(1));

        assertThat(armadilha.recusa(sessao, "")).contains(Motivo.RAPIDO_DEMAIS);
    }

    @Test
    @DisplayName("concluído: a hora sai da sessão e um novo envio precisa abrir o formulário de novo")
    void concluidoLimpaASessao() {
        ArmadilhaDeRobos armadilha = armadilha(Duration.ofSeconds(3));
        armadilha.formularioAberto(sessao);
        relogio.avancar(Duration.ofSeconds(10));
        armadilha.concluido(sessao);

        assertThat(sessao.getAttribute(ArmadilhaDeRobos.atributoDaSessao("teste"))).isNull();
        assertThat(armadilha.recusa(sessao, "")).contains(Motivo.FORMULARIO_NAO_ABERTO);
    }

    @Test
    @DisplayName("formulários diferentes não dividem a hora de abertura")
    void formulariosSeparados() {
        ArmadilhaDeRobos cadastro = new ArmadilhaDeRobos("cadastro", "p", Duration.ofSeconds(3), relogio);
        ArmadilhaDeRobos contato = new ArmadilhaDeRobos("contato", "p", Duration.ofSeconds(3), relogio);
        cadastro.formularioAberto(sessao);
        relogio.avancar(Duration.ofSeconds(10));

        assertThat(cadastro.recusa(sessao, "")).isEmpty();
        assertThat(contato.recusa(sessao, "")).contains(Motivo.FORMULARIO_NAO_ABERTO);
    }

    @Test
    @DisplayName("tempo mínimo 0 desliga só a conferência do tempo: campo-isca e abertura continuam valendo")
    void tempoZero() {
        ArmadilhaDeRobos armadilha = armadilha(Duration.ZERO);
        assertThat(armadilha.recusa(sessao, "")).contains(Motivo.FORMULARIO_NAO_ABERTO);
        armadilha.formularioAberto(sessao);

        assertThat(armadilha.recusa(sessao, "")).isEmpty();
        assertThat(armadilha.recusa(sessao, "x")).contains(Motivo.CAMPO_ISCA_PREENCHIDO);
    }

    @Test
    @DisplayName("aceita de 1 s a 1 min")
    void limitesAceitos() {
        armadilha(Duration.ofSeconds(1));
        armadilha(Duration.ofMinutes(1));
    }

    @ParameterizedTest(name = "{0} ms")
    @ValueSource(longs = {-1, 3, 999, 60_001, 180_000})
    @DisplayName("tempo negativo, sem unidade (vira milissegundos) ou acima de 1 min impede a aplicação de subir")
    void tempoInvalido(long milissegundos) {
        assertThatThrownBy(() -> armadilha(Duration.ofMillis(milissegundos)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("agendamento.teste.tempo-minimo")
                .hasMessageContaining("ex.: 3s");
    }
}
