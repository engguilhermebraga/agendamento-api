package com.guilhermebraga.agendamento_api.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.EnumSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("HorarioFuncionamento — dias da semana, feriados e expediente")
class HorarioFuncionamentoPropriedadesTest {

    private static final LocalTime OITO = LocalTime.of(8, 0);
    private static final LocalTime DEZOITO = LocalTime.of(18, 0);
    /** 2026-12-06 é domingo; 2026-12-07, segunda. */
    private static final LocalDate DOMINGO = LocalDate.of(2026, 12, 6);
    private static final LocalDate SEGUNDA = LocalDate.of(2026, 12, 7);

    @EnableConfigurationProperties(HorarioFuncionamento.class)
    static class Config {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Config.class);

    @Test
    @DisplayName("padrão: abre todos os dias, 08:00 às 18:00, sem feriados")
    void padrao() {
        HorarioFuncionamento h = HorarioFuncionamento.padrao();

        assertThat(h.abertoEm(DOMINGO)).isTrue();
        assertThat(h.descricaoExpediente()).isEqualTo("08:00 às 18:00");
        assertThat(h.motivoFechado(DOMINGO)).isEmpty();
    }

    @Test
    @DisplayName("dia da semana fora da lista fica fechado, com o nome do dia em português")
    void diaDaSemanaFechado() {
        HorarioFuncionamento h = new HorarioFuncionamento(OITO, DEZOITO,
                EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.SATURDAY), null);

        assertThat(h.abertoEm(DOMINGO)).isFalse();
        assertThat(h.motivoFechado(DOMINGO)).contains("domingo");
        assertThat(h.abertoEm(SEGUNDA)).isTrue();
        assertThat(h.proximoDiaAberto(DOMINGO)).isEqualTo(SEGUNDA);
    }

    @Test
    @DisplayName("feriado fixo (MM-dd) repete todo ano; avulso (yyyy-MM-dd) vale só naquela data")
    void feriados() {
        HorarioFuncionamento h = new HorarioFuncionamento(OITO, DEZOITO, null, List.of("12-25", " 2027-02-09 ", ""));

        assertThat(h.abertoEm(LocalDate.of(2026, 12, 25))).isFalse();
        assertThat(h.abertoEm(LocalDate.of(2031, 12, 25))).isFalse();
        assertThat(h.motivoFechado(LocalDate.of(2026, 12, 25))).contains("feriado");
        assertThat(h.abertoEm(LocalDate.of(2027, 2, 9))).isFalse();
        assertThat(h.abertoEm(LocalDate.of(2028, 2, 9))).isTrue();
    }

    @Test
    @DisplayName("feriado em formato inválido ou expediente invertido impedem a aplicação de subir")
    void configuracaoInvalida() {
        assertThatThrownBy(() -> new HorarioFuncionamento(OITO, DEZOITO, null, List.of("25/12")))
                .hasMessageContaining("\"25/12\"").hasMessageContaining("MM-dd");
        assertThatThrownBy(() -> new HorarioFuncionamento(OITO, DEZOITO, null, List.of("13-40")))
                .hasMessageContaining("\"13-40\"");
        assertThatThrownBy(() -> new HorarioFuncionamento(DEZOITO, OITO, null, null))
                .hasMessageContaining("precisa ser anterior");
    }

    @Test
    @DisplayName("lido das propriedades (como as variáveis AGENDAMENTO_HORARIO_*)")
    void lidoDasPropriedades() {
        runner.withPropertyValues(
                        "agendamento.horario.inicio=09:00",
                        "agendamento.horario.fim=17:30",
                        "agendamento.horario.dias=monday,tuesday,wednesday,thursday,friday",
                        "agendamento.horario.feriados=01-01,2026-12-24")
                .run(ctx -> {
                    HorarioFuncionamento h = ctx.getBean(HorarioFuncionamento.class);
                    assertThat(h.descricaoExpediente()).isEqualTo("09:00 às 17:30");
                    assertThat(h.abertoEm(LocalDate.of(2026, 12, 5))).as("sábado").isFalse();
                    assertThat(h.abertoEm(LocalDate.of(2026, 12, 24))).isFalse();
                    assertThat(h.abertoEm(LocalDate.of(2026, 12, 23))).isTrue();
                });
        runner.run(ctx -> assertThat(ctx.getBean(HorarioFuncionamento.class).abertoEm(DOMINGO)).isTrue());
        // O docker compose repassa as variáveis vazias quando ninguém as define: vale o padrão
        runner.withPropertyValues("agendamento.horario.dias=", "agendamento.horario.feriados=")
                .run(ctx -> assertThat(ctx.getBean(HorarioFuncionamento.class).abertoEm(DOMINGO)).isTrue());
        runner.withPropertyValues("agendamento.horario.feriados=31/12")
                .run(ctx -> assertThat(ctx).hasFailed());
    }
}
