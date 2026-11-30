package com.guilhermebraga.agendamento_api.service;

import com.guilhermebraga.agendamento_api.config.HorarioFuncionamento;
import com.guilhermebraga.agendamento_api.dto.request.AgendamentoRequest;
import com.guilhermebraga.agendamento_api.entity.Agendamento;
import com.guilhermebraga.agendamento_api.entity.Cliente;
import com.guilhermebraga.agendamento_api.entity.Profissional;
import com.guilhermebraga.agendamento_api.entity.Servico;
import com.guilhermebraga.agendamento_api.entity.StatusAgendamento;
import com.guilhermebraga.agendamento_api.exception.BusinessException;
import com.guilhermebraga.agendamento_api.mapper.AgendamentoMapper;
import com.guilhermebraga.agendamento_api.repository.AgendamentoRepository;
import com.guilhermebraga.agendamento_api.repository.ClienteRepository;
import com.guilhermebraga.agendamento_api.repository.ProfissionalRepository;
import com.guilhermebraga.agendamento_api.repository.ServicoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.temporal.TemporalAdjusters;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Regras de horário comuns a API, painel e portal: dentro do expediente
 * (padrão 08:00 às 18:00, contando a duração do serviço) e nunca no passado.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("AgendamentoService — horário de funcionamento e data passada")
class RegrasDeHorarioTest {

    @Mock private AgendamentoRepository agendamentoRepository;
    @Mock private ClienteRepository clienteRepository;
    @Mock private ProfissionalRepository profissionalRepository;
    @Mock private ServicoRepository servicoRepository;
    @Mock private AgendamentoMapper agendamentoMapper;

    @Spy private HorarioFuncionamento horario = HorarioFuncionamento.padrao();

    @InjectMocks
    private AgendamentoService service;

    private final LocalDate amanha = LocalDate.now().plusDays(1);
    private Agendamento existente;

    @BeforeEach
    void setUp() {
        Cliente cliente = Cliente.builder().id(1L).nome("Maria").build();
        Profissional profissional = Profissional.builder().id(1L).nome("Ana").build();
        Servico servico = Servico.builder().id(1L).nome("Massagem").duracaoMinutos(60)
                .preco(new BigDecimal("120.00")).build();
        existente = Agendamento.builder().id(9L).cliente(cliente).profissional(profissional).servico(servico)
                .dataHora(amanha.atTime(10, 0)).dataHoraFim(amanha.atTime(11, 0))
                .status(StatusAgendamento.AGENDADO).build();

        when(clienteRepository.findById(1L)).thenReturn(Optional.of(cliente));
        when(profissionalRepository.findById(1L)).thenReturn(Optional.of(profissional));
        when(profissionalRepository.findByIdComBloqueio(1L)).thenReturn(Optional.of(profissional));
        when(servicoRepository.findById(1L)).thenReturn(Optional.of(servico));
        when(agendamentoRepository.findById(9L)).thenReturn(Optional.of(existente));
        when(agendamentoRepository.findConflitosHorario(anyLong(), any(), any(), anyList())).thenReturn(List.of());
        when(agendamentoRepository.findConflitosHorarioExcluindoId(anyLong(), any(), any(), anyList(), anyLong()))
                .thenReturn(List.of());
        when(agendamentoMapper.toEntity(any(), any(), any(), any())).thenReturn(existente);
        when(agendamentoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    private static AgendamentoRequest request(LocalDateTime dataHora) {
        return AgendamentoRequest.builder().clienteId(1L).profissionalId(1L).servicoId(1L).dataHora(dataHora).build();
    }

    @ParameterizedTest(name = "{0} com serviço de 60 min → recusado")
    @CsvSource({"07:30", "07:59", "17:30", "18:00", "22:00", "00:00"})
    @DisplayName("fora do expediente: recusado na API/painel e no portal")
    void foraDoExpediente(LocalTime hora) {
        LocalDateTime dataHora = amanha.atTime(hora);

        assertThatThrownBy(() -> service.criar(request(dataHora)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("08:00 às 18:00");
        assertThatThrownBy(() -> service.criarPeloPortal(1L, 1L, 1L, dataHora))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("08:00 às 18:00");
        verify(agendamentoRepository, never()).save(any());
    }

    @ParameterizedTest(name = "{0} com serviço de 60 min → aceito")
    @CsvSource({"08:00", "12:30", "17:00"})
    @DisplayName("dentro do expediente, terminando até 18:00: aceito")
    void dentroDoExpediente(LocalTime hora) {
        LocalDateTime dataHora = amanha.atTime(hora);

        assertThatCode(() -> service.criar(request(dataHora))).doesNotThrowAnyException();
        assertThatCode(() -> service.criarPeloPortal(1L, 1L, 1L, dataHora)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("data no passado: recusada no portal e no painel (a API já barra com @Future)")
    void dataPassada() {
        LocalDateTime ontem = LocalDate.now().minusDays(1).atTime(10, 0);

        assertThatThrownBy(() -> service.criarPeloPortal(1L, 1L, 1L, ontem))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("passado");
        assertThatThrownBy(() -> service.criar(request(ontem)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("passado");
        verify(agendamentoRepository, never()).save(any());
    }

    @Test
    @DisplayName("atualizar para fora do expediente: recusado")
    void atualizarParaForaDoExpediente() {
        assertThatThrownBy(() -> service.atualizar(9L, request(amanha.atTime(19, 0))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("08:00 às 18:00");
        verify(agendamentoRepository, never()).save(any());
    }

    @Test
    @DisplayName("atualizar agendamento já passado sem mudar a data: permitido (ex.: trocar o cliente)")
    void atualizarPassadoSemMudarData() {
        LocalDateTime ontem = LocalDate.now().minusDays(1).atTime(10, 0);
        existente.setDataHora(ontem);
        existente.setDataHoraFim(ontem.plusMinutes(60));

        assertThatCode(() -> service.atualizar(9L, request(ontem))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("atualizar movendo a data para o passado: recusado")
    void atualizarParaOPassado() {
        assertThatThrownBy(() -> service.atualizar(9L, request(LocalDate.now().minusDays(1).atTime(10, 0))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("passado");
    }

    /** Serviço com a clínica fechada aos domingos e num feriado avulso. */
    private AgendamentoService servicoComDiasFechados(LocalDate feriado) {
        HorarioFuncionamento config = new HorarioFuncionamento(LocalTime.of(8, 0), LocalTime.of(18, 0),
                EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.SATURDAY), List.of(feriado.toString()));
        return new AgendamentoService(agendamentoRepository, clienteRepository, profissionalRepository,
                servicoRepository, agendamentoMapper, config);
    }

    @Test
    @DisplayName("dia em que a clínica não abre (domingo ou feriado): recusado e sem horários na lista")
    void diaFechado() {
        LocalDate domingo = LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.SUNDAY));
        LocalDate feriado = domingo.plusDays(2); // terça
        AgendamentoService fechado = servicoComDiasFechados(feriado);

        assertThatThrownBy(() -> fechado.criar(request(domingo.atTime(10, 0))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("não abre neste dia (domingo)");
        assertThatThrownBy(() -> fechado.criarPeloPortal(1L, 1L, 1L, feriado.atTime(10, 0)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("(feriado)");
        assertThat(fechado.buscarHorariosDisponiveis(1L, 1L, domingo)).isEmpty();
        assertThat(fechado.buscarHorariosDisponiveis(1L, 1L, feriado)).isEmpty();
        // segunda abre normalmente
        assertThatCode(() -> fechado.criar(request(domingo.plusDays(1).atTime(10, 0)))).doesNotThrowAnyException();
        assertThat(fechado.buscarHorariosDisponiveis(1L, 1L, domingo.plusDays(1))).contains(LocalTime.of(8, 0));
        verify(agendamentoRepository, org.mockito.Mockito.times(1)).save(any());
    }
}
