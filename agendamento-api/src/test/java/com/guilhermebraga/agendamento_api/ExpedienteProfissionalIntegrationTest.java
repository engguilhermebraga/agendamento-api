package com.guilhermebraga.agendamento_api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.guilhermebraga.agendamento_api.entity.Cliente;
import com.guilhermebraga.agendamento_api.entity.Profissional;
import com.guilhermebraga.agendamento_api.entity.Servico;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Expediente próprio do profissional: quando definido, substitui o geral (08:00 às 18:00) nas
 * regras de agendamento e na lista de horários do portal. Dias e feriados continuam os da clínica.
 */
@SpringBootTest
@Transactional
@WithMockUser(roles = "ADMIN")
@DisplayName("Expediente por profissional — API, painel e portal")
class ExpedienteProfissionalIntegrationTest {

    @Autowired private WebApplicationContext context;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private ProfissionalRepository profissionalRepository;
    @Autowired private ServicoRepository servicoRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private MockMvc mockMvc;
    private Cliente cliente;
    private Servico servico60;
    private final LocalDate data = LocalDate.now().plusDays(6);

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        cliente = clienteRepository.save(Cliente.builder().nome("Cliente Expediente").email("exp@teste.com")
                .telefone("98999996666").cpf("99988877766").build());
        servico60 = servicoRepository.save(Servico.builder().nome("Servico 60").duracaoMinutos(60)
                .preco(new BigDecimal("60.00")).build());
    }

    private static String profissionalJson(String email, String inicio, String fim) {
        String horarios = (inicio == null ? "" : ",\"horarioInicio\":\"" + inicio + "\"")
                + (fim == null ? "" : ",\"horarioFim\":\"" + fim + "\"");
        return "{\"nome\":\"Prof Expediente\",\"especialidade\":\"Corte\",\"email\":\"" + email
                + "\",\"telefone\":\"98999997777\"" + horarios + "}";
    }

    private long criarProfissionalApi(String email, String inicio, String fim) throws Exception {
        String corpo = mockMvc.perform(post("/api/v1/profissionais").contentType(MediaType.APPLICATION_JSON)
                        .content(profissionalJson(email, inicio, fim)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(corpo).get("id").asLong();
    }

    private String agendamentoJson(long profissionalId, String hora) {
        return """
                {"clienteId":%d,"profissionalId":%d,"servicoId":%d,"dataHora":"%sT%s:00"}
                """.formatted(cliente.getId(), profissionalId, servico60.getId(), data, hora);
    }

    @Test
    @DisplayName("API de profissional: expediente salvo e devolvido; só um dos horários ou início ≥ fim → 409")
    void cadastroDoExpediente() throws Exception {
        String corpo = mockMvc.perform(post("/api/v1/profissionais").contentType(MediaType.APPLICATION_JSON)
                        .content(profissionalJson("p1@exp.com", "10:00", "14:00")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.horarioInicio").value("10:00"))
                .andExpect(jsonPath("$.horarioFim").value("14:00"))
                .andReturn().getResponse().getContentAsString();
        long id = objectMapper.readTree(corpo).get("id").asLong();

        mockMvc.perform(post("/api/v1/profissionais").contentType(MediaType.APPLICATION_JSON)
                        .content(profissionalJson("p2@exp.com", "10:00", null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.mensagem").value(containsString("início e o fim")));
        mockMvc.perform(post("/api/v1/profissionais").contentType(MediaType.APPLICATION_JSON)
                        .content(profissionalJson("p3@exp.com", "14:00", "10:00")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.mensagem").value(containsString("anterior")));
        mockMvc.perform(post("/api/v1/profissionais").contentType(MediaType.APPLICATION_JSON)
                        .content(profissionalJson("p4@exp.com", "25:00", "26:00")))
                .andExpect(status().isBadRequest());

        // PUT sem os horários volta ao expediente geral
        mockMvc.perform(put("/api/v1/profissionais/" + id).contentType(MediaType.APPLICATION_JSON)
                        .content(profissionalJson("p1@exp.com", null, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.horarioInicio").doesNotExist());
        assertThat(profissionalRepository.findById(id)).get()
                .extracting(Profissional::getHorarioInicio).isNull();
    }

    @Test
    @DisplayName("agendamento respeita o expediente do profissional (10:00–14:00) e o geral para quem não tem")
    void agendamentoNoExpedienteDoProfissional() throws Exception {
        long comExpediente = criarProfissionalApi("p5@exp.com", "10:00", "14:00");
        long semExpediente = criarProfissionalApi("p6@exp.com", null, null);

        for (String hora : List.of("09:00", "13:30", "14:00")) {
            mockMvc.perform(post("/api/v1/agendamentos").contentType(MediaType.APPLICATION_JSON)
                            .content(agendamentoJson(comExpediente, hora)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.mensagem").value(containsString("10:00 às 14:00")));
        }
        mockMvc.perform(post("/api/v1/agendamentos").contentType(MediaType.APPLICATION_JSON)
                        .content(agendamentoJson(comExpediente, "13:00")))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/agendamentos").contentType(MediaType.APPLICATION_JSON)
                        .content(agendamentoJson(semExpediente, "08:00")))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("portal: lista de horários usa o expediente do profissional")
    void portalUsaExpedienteDoProfissional() throws Exception {
        long id = criarProfissionalApi("p7@exp.com", "10:00", "14:00");
        MockHttpSession sessao = new MockHttpSession();
        sessao.setAttribute("clienteLogado", cliente);
        mockMvc.perform(post("/portal/agendar/servico").session(sessao).with(csrf())
                .param("servicoId", servico60.getId().toString()));
        mockMvc.perform(post("/portal/agendar/profissional").session(sessao).with(csrf())
                .param("profissionalId", String.valueOf(id)));

        @SuppressWarnings("unchecked")
        List<LocalTime> horarios = (List<LocalTime>) mockMvc.perform(get("/portal/agendar/horario")
                        .session(sessao).param("data", data.toString()))
                .andReturn().getModelAndView().getModel().get("horarios");

        assertThat(horarios).first().isEqualTo(LocalTime.of(10, 0));
        assertThat(horarios).last().isEqualTo(LocalTime.of(13, 0));
    }

    @Test
    @DisplayName("painel: formulário salva o expediente, mostra na edição e recusa só um dos horários")
    void painel() throws Exception {
        mockMvc.perform(post("/web/profissionais").with(csrf())
                        .param("nome", "Prof Painel").param("especialidade", "Corte")
                        .param("email", "painel@exp.com").param("telefone", "98999998888")
                        .param("horarioInicio", "10:00").param("horarioFim", "14:00"))
                .andExpect(flash().attribute("mensagemSucesso", containsString("cadastrado")));
        Profissional salvo = profissionalRepository.findByEmail("painel@exp.com").orElseThrow();
        assertThat(salvo.getHorarioInicio()).isEqualTo(LocalTime.of(10, 0));

        mockMvc.perform(get("/web/profissionais/" + salvo.getId() + "/editar"))
                .andExpect(content().string(containsString("value=\"10:00\"")));
        mockMvc.perform(get("/web/profissionais"))
                .andExpect(content().string(containsString("10:00 às 14:00")));

        mockMvc.perform(post("/web/profissionais").with(csrf())
                        .param("nome", "Prof Painel 2").param("especialidade", "Corte")
                        .param("email", "painel2@exp.com").param("telefone", "98999998888")
                        .param("horarioInicio", "10:00").param("horarioFim", ""))
                .andExpect(flash().attribute("mensagemErro", containsString("início e o fim")));
        assertThat(profissionalRepository.findByEmail("painel2@exp.com")).isEmpty();
    }
}
