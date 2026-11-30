package com.guilhermebraga.agendamento_api.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.MonthDay;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Horário de funcionamento da clínica, lido de {@code agendamento.horario.*}
 * (ou das variáveis {@code AGENDAMENTO_HORARIO_*}):
 * <ul>
 *   <li>{@code inicio} e {@code fim}: expediente do dia (padrão 08:00 às 18:00);</li>
 *   <li>{@code dias}: dias da semana em que abre, em inglês ({@code MONDAY,...,SATURDAY}).
 *       Padrão: todos os dias;</li>
 *   <li>{@code feriados}: datas fechadas. {@code MM-dd} repete todo ano (ex.: {@code 12-25}),
 *       {@code yyyy-MM-dd} vale só naquele dia (ex.: {@code 2027-02-09}).</li>
 * </ul>
 * Configuração inválida impede a aplicação de subir, com uma mensagem dizendo o que corrigir.
 */
@ConfigurationProperties("agendamento.horario")
public class HorarioFuncionamento {

    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter FERIADO_FIXO = DateTimeFormatter.ofPattern("MM-dd");
    private static final Locale PT_BR = Locale.of("pt", "BR");

    private final LocalTime inicio;
    private final LocalTime fim;
    private final Set<DayOfWeek> dias;
    private final Set<MonthDay> feriadosFixos = new HashSet<>();
    private final Set<LocalDate> feriadosAvulsos = new HashSet<>();

    public HorarioFuncionamento(@DefaultValue("08:00") LocalTime inicio,
                                @DefaultValue("18:00") LocalTime fim,
                                Set<DayOfWeek> dias,
                                List<String> feriados) {
        if (!inicio.isBefore(fim)) {
            throw new IllegalStateException("agendamento.horario.inicio (" + inicio.format(HORA)
                    + ") precisa ser anterior a agendamento.horario.fim (" + fim.format(HORA) + ").");
        }
        this.inicio = inicio;
        this.fim = fim;
        this.dias = dias == null || dias.isEmpty() ? EnumSet.allOf(DayOfWeek.class) : EnumSet.copyOf(dias);
        if (feriados != null) {
            feriados.stream().map(String::trim).filter(f -> !f.isEmpty()).forEach(this::adicionarFeriado);
        }
    }

    /** Expediente padrão (08:00 às 18:00, todos os dias, sem feriados), para testes sem Spring. */
    public static HorarioFuncionamento padrao() {
        return new HorarioFuncionamento(LocalTime.of(8, 0), LocalTime.of(18, 0), null, null);
    }

    private void adicionarFeriado(String valor) {
        try {
            if (valor.length() == 5) {
                feriadosFixos.add(MonthDay.parse(valor, FERIADO_FIXO));
            } else {
                feriadosAvulsos.add(LocalDate.parse(valor));
            }
        } catch (DateTimeException e) {
            throw new IllegalStateException("agendamento.horario.feriados: valor inválido \"" + valor
                    + "\". Use MM-dd para feriado de todo ano (ex.: 12-25) ou yyyy-MM-dd para uma data (ex.: 2027-02-09).");
        }
    }

    public LocalTime getInicio() {
        return inicio;
    }

    public LocalTime getFim() {
        return fim;
    }

    public boolean isFeriado(LocalDate data) {
        return feriadosAvulsos.contains(data) || feriadosFixos.contains(MonthDay.from(data));
    }

    public boolean abertoEm(LocalDate data) {
        return dias.contains(data.getDayOfWeek()) && !isFeriado(data);
    }

    /** Por que a clínica está fechada na data ("feriado" ou o dia da semana), ou vazio se abre. */
    public Optional<String> motivoFechado(LocalDate data) {
        if (isFeriado(data)) {
            return Optional.of("feriado");
        }
        if (!dias.contains(data.getDayOfWeek())) {
            return Optional.of(data.getDayOfWeek().getDisplayName(TextStyle.FULL, PT_BR));
        }
        return Optional.empty();
    }

    /** O atendimento inteiro cabe no expediente geral do mesmo dia. */
    public boolean cabeNoExpediente(LocalDateTime inicioAtendimento, LocalDateTime fimAtendimento) {
        return cabeNoExpediente(inicioAtendimento, fimAtendimento, inicio, fim);
    }

    /** O atendimento inteiro cabe no expediente informado (ex.: o do profissional), no mesmo dia. */
    public static boolean cabeNoExpediente(LocalDateTime inicioAtendimento, LocalDateTime fimAtendimento,
                                           LocalTime inicioExpediente, LocalTime fimExpediente) {
        return inicioAtendimento.toLocalDate().equals(fimAtendimento.toLocalDate())
                && !inicioAtendimento.toLocalTime().isBefore(inicioExpediente)
                && !fimAtendimento.toLocalTime().isAfter(fimExpediente);
    }

    /** "08:00 às 18:00", para mensagens. */
    public String descricaoExpediente() {
        return descricao(inicio, fim);
    }

    public static String descricao(LocalTime inicioExpediente, LocalTime fimExpediente) {
        return inicioExpediente.format(HORA) + " às " + fimExpediente.format(HORA);
    }

    /** Primeiro dia aberto a partir da data informada (inclusive). */
    public LocalDate proximoDiaAberto(LocalDate aPartirDe) {
        LocalDate dia = aPartirDe;
        // 366 dias cobrem qualquer combinação de feriados fixos; dias vazios nunca acontece (padrão: todos)
        for (int i = 0; i < 366 && !abertoEm(dia); i++) {
            dia = dia.plusDays(1);
        }
        return dia;
    }
}
