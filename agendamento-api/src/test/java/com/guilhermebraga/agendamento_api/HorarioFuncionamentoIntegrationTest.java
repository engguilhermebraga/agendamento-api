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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Horário de funcionamento (08:00 às 18:00) valido nas três entradas: API, painel e portal.
 */
@SpringBootTest
@Transactional
@WithMockUser(roles = "ADMIN")
@DisplayName("Horário de funcionamento — API, painel e portal")
class HorarioFuncionamentoIntegrationTest {

    @Autowired private WebApplicationContext context;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private ProfissionalRepository profissionalRepository;
    @Autowired private ServicoRepository servicoRepository;
    @Autowired private AgendamentoRepository agendamentoRepository;

    private MockMvc mockMvc;
    private Cliente cliente;
    private Profissional profissional;
    private Servico servico;
    private final LocalDate data = LocalDate.now().plusDays(5);

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        cliente = clienteRepository.save(Cliente.builder().nome("Cliente Horario").email("horario@teste.com")
                .telefone("98999992222").cpf("11122233344").build());
        profissional = profissionalRepository.save(Profissional.builder().nome("Prof Horario")
                .especialidade("Corte").email("prof.horario@teste.com").telefone("98999993333").build());
        servico = servicoRepository.save(Servico.builder().nome("Servico Horario").duracaoMinutos(60)
                .preco(new BigDecimal("50.00")).build());
    }

    private String json(String hora) {
        return """
                {"clienteId":%d,"profissionalId":%d,"servicoId":%d,"dataHora":"%sT%s:00"}
                """.formatted(cliente.getId(), profissional.getId(), servico.getId(), data, hora);
    }

    @Test
    @DisplayName("API: 22:00 → 409 com a mensagem do expediente; 10:00 → 201")
    void api() throws Exception {
        mockMvc.perform(post("/api/v1/agendamentos").contentType(MediaType.APPLICATION_JSON).content(json("22:00")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.mensagem").value(containsString("08:00 às 18:00")));
        mockMvc.perform(post("/api/v1/agendamentos").contentType(MediaType.APPLICATION_JSON).content(json("10:00")))
                .andExpect(status().isCreated());
        assertThat(agendamentoRepository.findByClienteId(cliente.getId())).hasSize(1);
    }

    @Test
    @DisplayName("painel: 22:00 volta ao formulário com a mensagem e não cria nada")
    void painel() throws Exception {
        mockMvc.perform(post("/web/agendamentos/salvar").with(csrf())
                        .param("clienteId", cliente.getId().toString())
                        .param("profissionalId", profissional.getId().toString())
                        .param("servicoId", servico.getId().toString())
                        .param("dataHora", data + "T22:00"))
                .andExpect(status().isOk())
                .andExpect(view().name("agendamentos/formulario"))
                .andExpect(model().attribute("mensagemErro", containsString("08:00 às 18:00")));
        assertThat(agendamentoRepository.findByClienteId(cliente.getId())).isEmpty();
    }

    @Test
    @DisplayName("portal: horário forjado às 22:00 volta à escolha de horário e não cria nada")
    void portalHorarioForjado() throws Exception {
        MockHttpSession sessao = new MockHttpSession();
        sessao.setAttribute("clienteLogado", cliente);

        mockMvc.perform(post("/portal/agendar/servico").session(sessao).with(csrf())
                .param("servicoId", servico.getId().toString()));
        mockMvc.perform(post("/portal/agendar/profissional").session(sessao).with(csrf())
                .param("profissionalId", profissional.getId().toString()));
        mockMvc.perform(post("/portal/agendar/horario").session(sessao).with(csrf())
                        .param("data", data.toString()).param("horario", "22:00"))
                .andExpect(redirectedUrl("/portal/agendar/confirmar"));

        mockMvc.perform(post("/portal/agendar/confirmar").session(sessao).with(csrf()))
                .andExpect(redirectedUrl("/portal/agendar/horario"))
                .andExpect(flash().attribute("mensagemErro", containsString("08:00 às 18:00")));
        assertThat(agendamentoRepository.findByClienteId(cliente.getId())).isEmpty();
    }

    @Test
    @DisplayName("portal: confirmar com o formulário vazio volta para a etapa que falta (antes dava 500)")
    void portalConfirmarSemEtapas() throws Exception {
        MockHttpSession sessao = new MockHttpSession();
        sessao.setAttribute("clienteLogado", cliente);

        mockMvc.perform(post("/portal/agendar/confirmar").session(sessao).with(csrf()))
                .andExpect(redirectedUrl("/portal/agendar/servico"));

        mockMvc.perform(post("/portal/agendar/servico").session(sessao).with(csrf())
                .param("servicoId", servico.getId().toString()));
        mockMvc.perform(post("/portal/agendar/confirmar").session(sessao).with(csrf()))
                .andExpect(redirectedUrl("/portal/agendar/profissional"));

        mockMvc.perform(post("/portal/agendar/profissional").session(sessao).with(csrf())
                .param("profissionalId", profissional.getId().toString()));
        mockMvc.perform(post("/portal/agendar/confirmar").session(sessao).with(csrf()))
                .andExpect(redirectedUrl("/portal/agendar/horario"));
        assertThat(agendamentoRepository.findByClienteId(cliente.getId())).isEmpty();
    }
}
