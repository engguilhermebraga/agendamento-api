package com.guilhermebraga.agendamento_api;

import com.guilhermebraga.agendamento_api.entity.Agendamento;
import com.guilhermebraga.agendamento_api.entity.Cliente;
import com.guilhermebraga.agendamento_api.entity.Profissional;
import com.guilhermebraga.agendamento_api.entity.Servico;
import com.guilhermebraga.agendamento_api.entity.StatusAgendamento;
import com.guilhermebraga.agendamento_api.repository.AgendamentoRepository;
import com.guilhermebraga.agendamento_api.repository.ClienteRepository;
import com.guilhermebraga.agendamento_api.repository.ProfissionalRepository;
import com.guilhermebraga.agendamento_api.repository.ServicoRepository;
import com.guilhermebraga.agendamento_api.service.AgendamentoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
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
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static com.guilhermebraga.agendamento_api.controller.portal.CadastroAbertoNosTestes.cadastroAberto;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Bugs encontrados no code review completo (xhigh), um teste por achado. */
@SpringBootTest
@Transactional
@WithMockUser(roles = "ADMIN")
@DisplayName("Correções do code review — horários, status, painel e portal")
class CorrecoesCodeReviewIntegrationTest {

    @Autowired private WebApplicationContext context;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private ProfissionalRepository profissionalRepository;
    @Autowired private ServicoRepository servicoRepository;
    @Autowired private AgendamentoRepository agendamentoRepository;
    @Autowired private AgendamentoService agendamentoService;

    private MockMvc mockMvc;
    private Cliente cliente;
    private Profissional profissional;
    private Servico servico30;
    private final LocalDate data = LocalDate.now().plusDays(4);

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        cliente = clienteRepository.save(Cliente.builder().nome("Cliente Review").email("review@teste.com")
                .telefone("98999990001").cpf("10120230344").build());
        profissional = profissionalRepository.save(Profissional.builder().nome("Prof Review")
                .especialidade("Corte").email("prof.review@teste.com").telefone("98999990002").build());
        servico30 = servicoRepository.save(Servico.builder().nome("Servico Review").duracaoMinutos(30)
                .preco(new BigDecimal("30.00")).build());
    }

    private Agendamento agendamento(LocalDateTime dataHora, StatusAgendamento status) {
        return agendamentoRepository.save(Agendamento.builder().cliente(cliente).profissional(profissional)
                .servico(servico30).dataHora(dataHora).dataHoraFim(dataHora.plusMinutes(30)).status(status).build());
    }

    private String agendamentoJson(LocalDateTime dataHora, String status) {
        return """
                {"clienteId":%d,"profissionalId":%d,"servicoId":%d,"dataHora":"%s"%s}
                """.formatted(cliente.getId(), profissional.getId(), servico30.getId(), dataHora,
                status == null ? "" : ",\"status\":\"" + status + "\"");
    }

    @Test
    @Timeout(5)
    @DisplayName("expediente até 23:59: a lista de horários termina (antes entrava em loop infinito)")
    void expedienteAteMeiaNoiteNaoTrava() {
        profissional.setHorarioInicio(LocalTime.of(22, 0));
        profissional.setHorarioFim(LocalTime.of(23, 59));

        List<LocalTime> horarios = agendamentoService.buscarHorariosDisponiveis(
                profissional.getId(), servico30.getId(), data);

        assertThat(horarios).containsExactly(LocalTime.of(22, 0), LocalTime.of(22, 30), LocalTime.of(23, 0));
    }

    @Test
    @DisplayName("data que já passou: nenhum horário livre")
    void dataPassadaSemHorarios() {
        assertThat(agendamentoService.buscarHorariosDisponiveis(
                profissional.getId(), servico30.getId(), LocalDate.now().minusDays(3))).isEmpty();
    }

    @Test
    @DisplayName("status: edição não pula etapas (AGENDADO → CONCLUIDO dá 409) e criação sempre começa AGENDADO")
    void statusSegueOFluxo() throws Exception {
        Agendamento existente = agendamento(data.atTime(10, 0), StatusAgendamento.AGENDADO);

        mockMvc.perform(put("/api/v1/agendamentos/" + existente.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content(agendamentoJson(existente.getDataHora(), "CONCLUIDO")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.mensagem").value(containsString("Transição de status inválida")));
        mockMvc.perform(put("/api/v1/agendamentos/" + existente.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content(agendamentoJson(existente.getDataHora(), "CONFIRMADO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMADO"));

        mockMvc.perform(post("/api/v1/agendamentos").contentType(MediaType.APPLICATION_JSON)
                        .content(agendamentoJson(data.atTime(15, 0), "CONCLUIDO")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("AGENDADO"));
    }

    @Test
    @DisplayName("editar agendamento antigo sem mudar a data, ou fora de um expediente alterado depois: permitido")
    void edicaoSemMudarHorario() throws Exception {
        Agendamento antigo = agendamento(LocalDate.now().minusDays(1).atTime(9, 0), StatusAgendamento.AGENDADO);
        Cliente outro = clienteRepository.save(Cliente.builder().nome("Outro Cliente").email("outro.review@teste.com")
                .telefone("98999990003").cpf("10120230355").build());
        String corpo = agendamentoJson(antigo.getDataHora(), null)
                .replace("\"clienteId\":" + cliente.getId(), "\"clienteId\":" + outro.getId());

        // API: o @Future só vale na criação
        mockMvc.perform(put("/api/v1/agendamentos/" + antigo.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content(corpo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clienteId").value(outro.getId()));

        // Expediente do profissional mudou para 10–14: o agendamento das 09:00 ainda pode ser editado
        Agendamento futuro = agendamento(data.atTime(9, 0), StatusAgendamento.AGENDADO);
        profissional.setHorarioInicio(LocalTime.of(10, 0));
        profissional.setHorarioFim(LocalTime.of(14, 0));
        mockMvc.perform(put("/api/v1/agendamentos/" + futuro.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content(agendamentoJson(futuro.getDataHora(), null)
                                .replace("\"clienteId\":" + cliente.getId(), "\"clienteId\":" + outro.getId())))
                .andExpect(status().isOk());
        // ...mas mover para outro horário fora do expediente continua recusado
        mockMvc.perform(put("/api/v1/agendamentos/" + futuro.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content(agendamentoJson(data.atTime(9, 30), null)))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("excluir profissional ou serviço com agendamentos: mensagem clara, sem SQL (API 409 e painel)")
    void exclusaoComHistorico() throws Exception {
        agendamento(data.atTime(10, 0), StatusAgendamento.CANCELADO);

        mockMvc.perform(delete("/api/v1/profissionais/" + profissional.getId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.mensagem").value(containsString("tem agendamentos no histórico")));
        mockMvc.perform(post("/web/servicos/" + servico30.getId() + "/deletar").with(csrf()))
                .andExpect(flash().attribute("mensagemErro", containsString("tem agendamentos no histórico")));
        assertThat(servicoRepository.findById(servico30.getId())).isPresent();
    }

    @Test
    @DisplayName("painel: serviço com duração negativa ou profissional com e-mail inválido não são gravados")
    void painelValidaFormularios() throws Exception {
        mockMvc.perform(post("/web/servicos").with(csrf())
                        .param("nome", "Servico Negativo").param("duracaoMinutos", "-30").param("preco", "10.00"))
                .andExpect(redirectedUrl("/web/servicos"))
                .andExpect(flash().attributeExists("mensagemErro"));
        assertThat(servicoRepository.findAll()).noneMatch(s -> s.getNome().equals("Servico Negativo"));

        mockMvc.perform(post("/web/profissionais").with(csrf())
                        .param("nome", "Prof Invalido").param("especialidade", "Corte")
                        .param("email", "nao-e-email").param("telefone", "98999990009"))
                .andExpect(flash().attribute("mensagemErro", containsString("e-mail válido")));
        assertThat(profissionalRepository.findByEmail("nao-e-email")).isEmpty();
    }

    @Test
    @DisplayName("painel: editar ID que não existe dá 404, não 500")
    void painelIdInexistente() throws Exception {
        mockMvc.perform(get("/web/servicos/999999/editar")).andExpect(status().isNotFound());
        mockMvc.perform(get("/web/profissionais/999999/editar")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("portal: cadastro com CPF formatado ou e-mail inválido volta ao formulário sem gravar (antes: 500)")
    void portalCadastroValidado() throws Exception {
        mockMvc.perform(post("/portal/cadastro").with(cadastroAberto()).with(csrf())
                        .param("nome", "Novo Cliente").param("email", "novo.portal@teste.com")
                        .param("telefone", "98999990010").param("cpf", "123.456.789-01")
                        .param("senha", "segredo123").param("confirmarSenha", "segredo123"))
                .andExpect(status().isOk())
                .andExpect(view().name("portal/cadastro"))
                .andExpect(model().attribute("mensagemErro", containsString("11 dígitos")));
        mockMvc.perform(post("/portal/cadastro").with(cadastroAberto()).with(csrf())
                        .param("nome", "Novo Cliente").param("email", "x")
                        .param("telefone", "98999990010").param("cpf", "12345678901")
                        .param("senha", "segredo123").param("confirmarSenha", "segredo123"))
                .andExpect(model().attribute("mensagemErro", containsString("e-mail válido")));
        assertThat(clienteRepository.findByEmail("novo.portal@teste.com")).isEmpty();
    }

    @Test
    @DisplayName("portal: logout apaga o agendamento pela metade (o próximo cliente não o vê)")
    void logoutLimpaAgendamentoEmAndamento() throws Exception {
        MockHttpSession sessao = new MockHttpSession();
        sessao.setAttribute("clienteLogado", cliente);
        mockMvc.perform(post("/portal/agendar/servico").session(sessao).with(csrf())
                .param("servicoId", servico30.getId().toString()));
        assertThat(sessao.getAttribute("novoAgendamento")).isNotNull();

        mockMvc.perform(post("/portal/logout").session(sessao).with(csrf()));

        assertThat(sessao.getAttribute("novoAgendamento")).isNull();
    }

    @Test
    @DisplayName("portal: profissional removido antes de confirmar volta ao início com aviso (antes: 500)")
    void portalProfissionalRemovido() throws Exception {
        MockHttpSession sessao = new MockHttpSession();
        sessao.setAttribute("clienteLogado", cliente);
        mockMvc.perform(post("/portal/agendar/servico").session(sessao).with(csrf())
                .param("servicoId", servico30.getId().toString()));
        mockMvc.perform(post("/portal/agendar/profissional").session(sessao).with(csrf())
                .param("profissionalId", profissional.getId().toString()));
        mockMvc.perform(post("/portal/agendar/horario").session(sessao).with(csrf())
                .param("data", data.toString()).param("horario", "10:00"));

        profissionalRepository.delete(profissional);
        profissionalRepository.flush();

        mockMvc.perform(post("/portal/agendar/confirmar").session(sessao).with(csrf()))
                .andExpect(redirectedUrl("/portal/agendar/servico"))
                .andExpect(flash().attribute("mensagemErro", containsString("não está mais disponível")));
        mockMvc.perform(post("/portal/meus-agendamentos/999999/cancelar").session(sessao).with(csrf()))
                .andExpect(redirectedUrl("/portal/meus-agendamentos"))
                .andExpect(flash().attribute("mensagemErro", containsString("não encontrado")));
    }
}
