package com.guilhermebraga.agendamento_api.controller.portal;

import com.guilhermebraga.agendamento_api.entity.Agendamento;
import com.guilhermebraga.agendamento_api.entity.Cliente;
import com.guilhermebraga.agendamento_api.entity.Profissional;
import com.guilhermebraga.agendamento_api.entity.Servico;
import com.guilhermebraga.agendamento_api.entity.StatusAgendamento;
import com.guilhermebraga.agendamento_api.repository.AgendamentoRepository;
import com.guilhermebraga.agendamento_api.repository.ClienteRepository;
import com.guilhermebraga.agendamento_api.repository.ProfissionalRepository;
import com.guilhermebraga.agendamento_api.repository.ServicoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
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
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Fluxo de agendamento do portal em 4 etapas (serviço → profissional → horário → confirmar).
 */
@SpringBootTest
@Transactional
@DisplayName("Portal — fluxo de agendamento em 4 etapas")
class PortalAgendamentoIntegrationTest {

    private static final String BASE = "/portal/agendar";

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ClienteRepository clienteRepository;
    @Autowired
    private ProfissionalRepository profissionalRepository;
    @Autowired
    private ServicoRepository servicoRepository;
    @Autowired
    private AgendamentoRepository agendamentoRepository;

    private MockMvc mockMvc;
    private MockHttpSession sessao;
    private Cliente cliente;
    private Profissional profissional;
    private Servico servico;
    private final LocalDate data = LocalDate.now().plusDays(7);

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

        cliente = clienteRepository.save(Cliente.builder()
                .nome("Cliente Teste").email("cliente.portal@teste.com")
                .telefone("98999990000").cpf("98765432100").build());
        profissional = profissionalRepository.save(Profissional.builder()
                .nome("Profissional Teste").especialidade("Corte")
                .email("prof.portal@teste.com").telefone("98999991111").build());
        servico = servicoRepository.save(Servico.builder()
                .nome("Corte Teste").duracaoMinutos(30).preco(new BigDecimal("40.00")).build());

        sessao = new MockHttpSession();
        sessao.setAttribute("clienteLogado", cliente);
    }

    /** Leva o formulário da sessão até a etapa de confirmação, com o horário dado. */
    private void escolherAte(LocalTime horario) throws Exception {
        mockMvc.perform(post(BASE + "/servico").session(sessao).with(csrf())
                        .param("servicoId", servico.getId().toString()))
                .andExpect(redirectedUrl(BASE + "/profissional"));
        mockMvc.perform(post(BASE + "/profissional").session(sessao).with(csrf())
                        .param("profissionalId", profissional.getId().toString()))
                .andExpect(redirectedUrl(BASE + "/horario"));
        mockMvc.perform(post(BASE + "/horario").session(sessao).with(csrf())
                        .param("data", data.toString()).param("horario", horario.toString()))
                .andExpect(redirectedUrl(BASE + "/confirmar"));
    }

    @Test
    @DisplayName("fluxo completo: cada etapa abre por GET e o agendamento é criado no fim")
    void fluxoCompleto() throws Exception {
        mockMvc.perform(get(BASE + "/servico").session(sessao))
                .andExpect(status().isOk())
                .andExpect(view().name("portal/agendar/servico"))
                .andExpect(content().string(containsString("Corte Teste")));

        mockMvc.perform(post(BASE + "/servico").session(sessao).with(csrf())
                        .param("servicoId", servico.getId().toString()))
                .andExpect(redirectedUrl(BASE + "/profissional"));
        mockMvc.perform(get(BASE + "/profissional").session(sessao))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Profissional Teste")));

        mockMvc.perform(post(BASE + "/profissional").session(sessao).with(csrf())
                        .param("profissionalId", profissional.getId().toString()))
                .andExpect(redirectedUrl(BASE + "/horario"));
        mockMvc.perform(get(BASE + "/horario").session(sessao).param("data", data.toString()))
                .andExpect(status().isOk())
                .andExpect(model().attribute("horarios", hasItem(LocalTime.of(8, 0))));

        mockMvc.perform(post(BASE + "/horario").session(sessao).with(csrf())
                        .param("data", data.toString()).param("horario", "10:00"))
                .andExpect(redirectedUrl(BASE + "/confirmar"));
        mockMvc.perform(get(BASE + "/confirmar").session(sessao))
                .andExpect(status().isOk())
                .andExpect(view().name("portal/agendar/confirmar"));

        mockMvc.perform(post(BASE + "/confirmar").session(sessao).with(csrf()))
                .andExpect(redirectedUrl("/portal/meus-agendamentos"))
                .andExpect(flash().attribute("mensagemSucesso", containsString("Corte Teste")));

        List<Agendamento> criados = agendamentoRepository.findByClienteId(cliente.getId());
        assertThat(criados).hasSize(1);
        assertThat(criados.getFirst().getDataHora()).isEqualTo(data.atTime(10, 0));
        assertThat(criados.getFirst().getProfissional().getId()).isEqualTo(profissional.getId());
        assertThat(sessao.getAttribute("novoAgendamento")).as("formulário sai da sessão").isNull();
    }

    @Test
    @DisplayName("horário ocupado não aparece na lista; se for confirmado mesmo assim, volta ao horário sem perder as escolhas")
    void horarioOcupado() throws Exception {
        agendamentoRepository.save(Agendamento.builder()
                .cliente(cliente).profissional(profissional).servico(servico)
                .dataHora(data.atTime(9, 0)).dataHoraFim(data.atTime(9, 30))
                .status(StatusAgendamento.AGENDADO).build());

        escolherAte(LocalTime.of(9, 0));
        mockMvc.perform(get(BASE + "/horario").session(sessao).param("data", data.toString()))
                .andExpect(model().attribute("horarios", not(hasItem(LocalTime.of(9, 0)))))
                .andExpect(model().attribute("horarios", hasItem(LocalTime.of(9, 30))));

        mockMvc.perform(post(BASE + "/confirmar").session(sessao).with(csrf()))
                .andExpect(redirectedUrl(BASE + "/horario"))
                .andExpect(flash().attribute("mensagemErro", containsString("já possui um agendamento")));

        assertThat(agendamentoRepository.findByClienteId(cliente.getId())).hasSize(1);
        // serviço e profissional continuam escolhidos: a tela de horário abre direto
        mockMvc.perform(get(BASE + "/horario").session(sessao))
                .andExpect(status().isOk())
                .andExpect(view().name("portal/agendar/horario"));
    }

    @Test
    @DisplayName("botão Agendar de um serviço já leva para a escolha do profissional")
    void servicoPreSelecionado() throws Exception {
        mockMvc.perform(get(BASE + "/servico").session(sessao).param("servicoId", servico.getId().toString()))
                .andExpect(redirectedUrl(BASE + "/profissional"));
        mockMvc.perform(get(BASE + "/profissional").session(sessao))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("etapa pulada volta para a etapa que falta")
    void etapaPulada() throws Exception {
        mockMvc.perform(get(BASE + "/profissional").session(sessao)).andExpect(redirectedUrl(BASE + "/servico"));
        mockMvc.perform(get(BASE + "/horario").session(sessao)).andExpect(redirectedUrl(BASE + "/profissional"));
        mockMvc.perform(get(BASE + "/confirmar").session(sessao)).andExpect(redirectedUrl(BASE + "/horario"));
    }

    @Test
    @DisplayName("sem cliente logado, volta para a identificação no portal")
    void semLogin() throws Exception {
        mockMvc.perform(get(BASE + "/servico")).andExpect(redirectedUrl("/portal"));
        mockMvc.perform(post(BASE + "/confirmar").with(csrf())).andExpect(redirectedUrl("/portal"));
    }

    @Test
    @DisplayName("links do portal apontam para o fluxo em 4 etapas, e o endereço antigo redireciona")
    void linksDoPortal() throws Exception {
        mockMvc.perform(get("/portal/servicos").session(sessao))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(BASE + "/servico?servicoId=" + servico.getId())))
                .andExpect(content().string(not(containsString("/portal/step1"))));
        mockMvc.perform(get("/portal").session(sessao))
                .andExpect(content().string(containsString(BASE + "/servico")));
        mockMvc.perform(get("/portal/meus-agendamentos").session(sessao))
                .andExpect(content().string(containsString(BASE + "/servico")));

        mockMvc.perform(get("/portal/step1")).andExpect(redirectedUrl(BASE + "/servico"));
    }
}
