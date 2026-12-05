package com.guilhermebraga.agendamento_api.controller.web.controller;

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
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Gate C1: os formulários de criar e editar agendamento do painel passam pela validação de entrada.
 * Campo vazio, data no passado (ao criar) ou valor que não se converte voltam ao formulário com a
 * mensagem do campo, sem gravar nada e sem "Erro inesperado", e a auditoria registra a recusa.
 */
@SpringBootTest
@Transactional
@ExtendWith(OutputCaptureExtension.class)
@WithMockUser(username = "admin.c1", roles = "ADMIN")
@DisplayName("Painel — validação dos formulários de agendamento (gate C1)")
class ValidacaoDoAgendamentoNoPainelIntegrationTest {

    private static final String AUDITORIA = AuditoriaDoPainel.LOGGER + " - usuario=admin.c1 ";

    @Autowired private WebApplicationContext context;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private ProfissionalRepository profissionalRepository;
    @Autowired private ServicoRepository servicoRepository;
    @Autowired private AgendamentoRepository agendamentoRepository;

    private MockMvc mockMvc;
    private Cliente cliente;
    private Profissional profissional;
    private Servico servico;
    private final String futuro = LocalDate.now().plusDays(6) + "T10:00";

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        cliente = clienteRepository.save(Cliente.builder().nome("Cliente C1").email("cliente.c1@teste.com")
                .telefone("98999991111").cpf("74000000011").build());
        profissional = profissionalRepository.save(Profissional.builder().nome("Prof C1").especialidade("Corte")
                .email("prof.c1@teste.com").telefone("98999991112").build());
        servico = servicoRepository.save(Servico.builder().nome("Servico C1").duracaoMinutos(30)
                .preco(new BigDecimal("30.00")).build());
    }

    private long agendamentosDoCliente() {
        return agendamentoRepository.findByClienteId(cliente.getId()).size();
    }

    @Test
    @DisplayName("criar sem data: volta ao formulário com a mensagem do campo, não grava e audita a validação")
    void criarSemData(CapturedOutput saida) throws Exception {
        int inicio = saida.getAll().length();

        mockMvc.perform(post("/web/agendamentos/salvar").with(csrf())
                        .param("clienteId", "" + cliente.getId()).param("profissionalId", "" + profissional.getId())
                        .param("servicoId", "" + servico.getId()))
                .andExpect(status().isOk())
                .andExpect(view().name("agendamentos/formulario"))
                .andExpect(model().attribute("mensagemErro", "A data e hora são obrigatórias."))
                .andExpect(model().attribute("clientes", org.hamcrest.Matchers.not(org.hamcrest.Matchers.empty())));

        assertThat(agendamentosDoCliente()).isZero();
        String depois = saida.getAll().substring(inicio);
        assertThat(depois).contains(AUDITORIA + "acao=agendamento.criar id=- resultado=recusada motivo=validacao")
                .doesNotContain("Erro inesperado ao criar agendamento");
    }

    @Test
    @DisplayName("criar sem nada: todas as mensagens dos obrigatórios, sem \"Erro inesperado\"")
    void criarVazio() throws Exception {
        mockMvc.perform(post("/web/agendamentos/salvar").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("agendamentos/formulario"))
                .andExpect(model().attribute("mensagemErro", allOf(
                        containsString("O ID do cliente é obrigatório."),
                        containsString("O ID do profissional é obrigatório."),
                        containsString("O ID do serviço é obrigatório."),
                        containsString("A data e hora são obrigatórias."))));
    }

    @Test
    @DisplayName("criar no passado: recusado pela validação, como na API")
    void criarNoPassado() throws Exception {
        mockMvc.perform(post("/web/agendamentos/salvar").with(csrf())
                        .param("clienteId", "" + cliente.getId()).param("profissionalId", "" + profissional.getId())
                        .param("servicoId", "" + servico.getId())
                        .param("dataHora", LocalDate.now().minusDays(2) + "T10:00"))
                .andExpect(status().isOk())
                .andExpect(view().name("agendamentos/formulario"))
                .andExpect(model().attribute("mensagemErro", "O agendamento deve ser para uma data futura."));

        assertThat(agendamentosDoCliente()).isZero();
    }

    @Test
    @DisplayName("data malformada: volta ao formulário com \"Valor inválido\", sem 400 nem o texto técnico do Spring")
    void dataMalformada() throws Exception {
        mockMvc.perform(post("/web/agendamentos/salvar").with(csrf())
                        .param("clienteId", "" + cliente.getId()).param("profissionalId", "" + profissional.getId())
                        .param("servicoId", "" + servico.getId()).param("dataHora", "abc"))
                .andExpect(status().isOk())
                .andExpect(view().name("agendamentos/formulario"))
                .andExpect(model().attribute("mensagemErro", allOf(
                        containsString("Valor inválido em data e hora."),
                        not(containsString("obrigatórias")),
                        not(containsString("java.")), not(containsString("Failed to convert")))));

        assertThat(agendamentosDoCliente()).isZero();
    }

    @Test
    @DisplayName("editar sem serviço: volta à edição com a mensagem e o status gravado, sem mudar nada, e audita com o id")
    void editarSemServico(CapturedOutput saida) throws Exception {
        LocalDateTime dataHora = LocalDate.now().plusDays(6).atTime(10, 0);
        Agendamento agendamento = agendamentoRepository.save(Agendamento.builder().cliente(cliente)
                .profissional(profissional).servico(servico).dataHora(dataHora).dataHoraFim(dataHora.plusMinutes(30))
                .status(StatusAgendamento.AGENDADO).build());
        int inicio = saida.getAll().length();

        mockMvc.perform(post("/web/agendamentos/atualizar/" + agendamento.getId()).with(csrf())
                        .param("clienteId", "" + cliente.getId()).param("profissionalId", "" + profissional.getId())
                        .param("dataHora", LocalDate.now().plusDays(6) + "T15:00").param("status", "CONFIRMADO"))
                .andExpect(status().isOk())
                .andExpect(view().name("agendamentos/editar"))
                .andExpect(model().attribute("mensagemErro", "O ID do serviço é obrigatório."))
                .andExpect(model().attribute("agendamentoId", agendamento.getId()))
                // O selo mostra o status gravado, não o enviado no formulário
                .andExpect(model().attribute("statusAtual", StatusAgendamento.AGENDADO))
                .andExpect(model().attribute("bloqueado", false));

        assertThat(agendamentoRepository.findById(agendamento.getId()).orElseThrow().getDataHora()).isEqualTo(dataHora);
        assertThat(saida.getAll().substring(inicio)).contains(AUDITORIA + "acao=agendamento.atualizar id="
                + agendamento.getId() + " resultado=recusada motivo=validacao");
    }

    @Test
    @DisplayName("fluxo válido continua igual: cria e edita com redirecionamento para a lista")
    void fluxoValido() throws Exception {
        mockMvc.perform(post("/web/agendamentos/salvar").with(csrf())
                        .param("clienteId", "" + cliente.getId()).param("profissionalId", "" + profissional.getId())
                        .param("servicoId", "" + servico.getId()).param("dataHora", futuro))
                .andExpect(redirectedUrl("/web/agendamentos/listar"));
        Long id = agendamentoRepository.findByClienteId(cliente.getId()).getFirst().getId();

        mockMvc.perform(post("/web/agendamentos/atualizar/" + id).with(csrf())
                        .param("clienteId", "" + cliente.getId()).param("profissionalId", "" + profissional.getId())
                        .param("servicoId", "" + servico.getId()).param("dataHora", LocalDate.now().plusDays(6) + "T14:00"))
                .andExpect(redirectedUrl("/web/agendamentos/listar"));

        assertThat(agendamentoRepository.findById(id).orElseThrow().getDataHora())
                .isEqualTo(LocalDate.now().plusDays(6).atTime(14, 0));
    }

    private Agendamento agendamento(LocalDateTime dataHora, StatusAgendamento status) {
        return agendamentoRepository.save(Agendamento.builder().cliente(cliente).profissional(profissional)
                .servico(servico).dataHora(dataHora).dataHoraFim(dataHora.plusMinutes(30)).status(status).build());
    }

    @Test
    @DisplayName("editar agendamento que não existe com campo vazio: volta à lista com \"não encontrado\" e audita assim")
    void editarInexistente(CapturedOutput saida) throws Exception {
        int inicio = saida.getAll().length();

        mockMvc.perform(post("/web/agendamentos/atualizar/999999").with(csrf())
                        .param("clienteId", "" + cliente.getId()).param("profissionalId", "" + profissional.getId()))
                .andExpect(redirectedUrl("/web/agendamentos/listar"))
                .andExpect(flash().attribute("mensagemErro", containsString("não encontrado")));

        assertThat(saida.getAll().substring(inicio))
                .contains(AUDITORIA + "acao=agendamento.atualizar id=999999 resultado=recusada motivo=nao-encontrado");
    }

    /** Regressão: antes, o "status atual" vinha do envio; sem ele, a tela quebrava ao montar o selo. */
    @Test
    @DisplayName("recusa pela regra (conflito de horário) sem o status no envio: volta à edição com o status gravado")
    void conflitoSemStatusNoEnvio() throws Exception {
        LocalDate dia = LocalDate.now().plusDays(6);
        Agendamento editado = agendamento(dia.atTime(9, 0), StatusAgendamento.AGENDADO);
        agendamento(dia.atTime(13, 0), StatusAgendamento.CONFIRMADO);

        mockMvc.perform(post("/web/agendamentos/atualizar/" + editado.getId()).with(csrf())
                        .param("clienteId", "" + cliente.getId()).param("profissionalId", "" + profissional.getId())
                        .param("servicoId", "" + servico.getId()).param("dataHora", dia + "T13:00"))
                .andExpect(status().isOk())
                .andExpect(view().name("agendamentos/editar"))
                .andExpect(model().attributeExists("mensagemErro"))
                .andExpect(model().attribute("statusAtual", StatusAgendamento.AGENDADO))
                .andExpect(model().attribute("bloqueado", false));

        assertThat(agendamentoRepository.findById(editado.getId()).orElseThrow().getDataHora()).isEqualTo(dia.atTime(9, 0));
    }

    @Test
    @DisplayName("agendamento concluído recusado na edição: a tela volta bloqueada, como ao abrir")
    void concluidoVoltaBloqueado() throws Exception {
        Agendamento concluido = agendamento(LocalDate.now().plusDays(6).atTime(16, 0), StatusAgendamento.CONCLUIDO);

        mockMvc.perform(post("/web/agendamentos/atualizar/" + concluido.getId()).with(csrf())
                        .param("clienteId", "" + cliente.getId()).param("profissionalId", "" + profissional.getId())
                        .param("servicoId", "" + servico.getId()).param("dataHora", LocalDate.now().plusDays(6) + "T17:00")
                        .param("status", "AGENDADO"))
                .andExpect(status().isOk())
                .andExpect(view().name("agendamentos/editar"))
                .andExpect(model().attribute("statusAtual", StatusAgendamento.CONCLUIDO))
                .andExpect(model().attribute("bloqueado", true));
    }
}
