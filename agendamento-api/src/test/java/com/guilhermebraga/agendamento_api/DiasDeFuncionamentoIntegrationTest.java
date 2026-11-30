package com.guilhermebraga.agendamento_api;

import com.guilhermebraga.agendamento_api.entity.Cliente;
import com.guilhermebraga.agendamento_api.entity.Profissional;
import com.guilhermebraga.agendamento_api.entity.Servico;
import com.guilhermebraga.agendamento_api.repository.AgendamentoRepository;
import com.guilhermebraga.agendamento_api.repository.ClienteRepository;
import com.guilhermebraga.agendamento_api.repository.ProfissionalRepository;
import com.guilhermebraga.agendamento_api.repository.ServicoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.TemporalAdjusters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Dias de funcionamento configurados por propriedade (como AGENDAMENTO_HORARIO_DIAS e
 * AGENDAMENTO_HORARIO_FERIADOS): fechado aos domingos e num feriado.
 */
@SpringBootTest
@Transactional
@WithMockUser(roles = "ADMIN")
@DisplayName("Dias de funcionamento — domingo e feriado configurados")
class DiasDeFuncionamentoIntegrationTest {

    private static final LocalDate DOMINGO = LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.SUNDAY));
    private static final LocalDate FERIADO = DOMINGO.plusDays(3); // quarta
    private static final LocalDate SEGUNDA = DOMINGO.plusDays(1);

    @DynamicPropertySource
    static void diasFechados(DynamicPropertyRegistry registry) {
        registry.add("agendamento.horario.dias", () -> "MONDAY,TUESDAY,WEDNESDAY,THURSDAY,FRIDAY,SATURDAY");
        // Só o feriado avulso: um fixo (ex.: 12-25) poderia cair na SEGUNDA usada como dia aberto
        // (feriado fixo é coberto em HorarioFuncionamentoPropriedadesTest)
        registry.add("agendamento.horario.feriados", FERIADO::toString);
    }

    @Autowired private WebApplicationContext context;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private ProfissionalRepository profissionalRepository;
    @Autowired private ServicoRepository servicoRepository;
    @Autowired private AgendamentoRepository agendamentoRepository;

    private MockMvc mockMvc;
    private Cliente cliente;
    private Profissional profissional;
    private Servico servico;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        cliente = clienteRepository.save(Cliente.builder().nome("Cliente Dias").email("dias@teste.com")
                .telefone("98999994444").cpf("55566677788").build());
        profissional = profissionalRepository.save(Profissional.builder().nome("Prof Dias")
                .especialidade("Corte").email("prof.dias@teste.com").telefone("98999995555").build());
        servico = servicoRepository.save(Servico.builder().nome("Servico Dias").duracaoMinutos(30)
                .preco(new BigDecimal("30.00")).build());
    }

    private String json(LocalDate data) {
        return """
                {"clienteId":%d,"profissionalId":%d,"servicoId":%d,"dataHora":"%sT10:00:00"}
                """.formatted(cliente.getId(), profissional.getId(), servico.getId(), data);
    }

    @Test
    @DisplayName("API: domingo e feriado → 409 com o motivo; segunda → 201")
    void api() throws Exception {
        mockMvc.perform(post("/api/v1/agendamentos").contentType(MediaType.APPLICATION_JSON).content(json(DOMINGO)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.mensagem").value(containsString("não abre neste dia (domingo)")));
        mockMvc.perform(post("/api/v1/agendamentos").contentType(MediaType.APPLICATION_JSON).content(json(FERIADO)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.mensagem").value(containsString("(feriado)")));
        mockMvc.perform(post("/api/v1/agendamentos").contentType(MediaType.APPLICATION_JSON).content(json(SEGUNDA)))
                .andExpect(status().isCreated());
        assertThat(agendamentoRepository.findByClienteId(cliente.getId())).hasSize(1);
    }

    @Test
    @DisplayName("portal: dia fechado não mostra horários; dia aberto mostra")
    void portal() throws Exception {
        MockHttpSession sessao = new MockHttpSession();
        sessao.setAttribute("clienteLogado", cliente);
        mockMvc.perform(post("/portal/agendar/servico").session(sessao).with(csrf())
                .param("servicoId", servico.getId().toString()));
        mockMvc.perform(post("/portal/agendar/profissional").session(sessao).with(csrf())
                .param("profissionalId", profissional.getId().toString()));

        mockMvc.perform(get("/portal/agendar/horario").session(sessao).param("data", DOMINGO.toString()))
                .andExpect(model().attribute("horarios", empty()));
        mockMvc.perform(get("/portal/agendar/horario").session(sessao).param("data", FERIADO.toString()))
                .andExpect(model().attribute("horarios", empty()));
        mockMvc.perform(get("/portal/agendar/horario").session(sessao).param("data", SEGUNDA.toString()))
                .andExpect(model().attribute("horarios", hasItem(LocalTime.of(8, 0))));
    }
}
