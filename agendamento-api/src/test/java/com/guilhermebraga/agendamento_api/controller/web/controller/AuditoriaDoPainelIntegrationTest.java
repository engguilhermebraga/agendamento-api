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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Trilha de auditoria do painel (gate 2b): cada ação que grava dados gera uma linha no log
 * {@code AUDITORIA} com quem fez, o quê, qual id e o resultado, inclusive quando é recusada, e sem
 * dado pessoal. Falhas simuladas do service (conflito do banco, erro inesperado) ficam em
 * {@link AuditoriaComFalhaNoServicoIntegrationTest}.
 */
@SpringBootTest
@Transactional
@ExtendWith(OutputCaptureExtension.class)
@WithMockUser(username = AuditoriaDoPainelIntegrationTest.USUARIO, roles = "ADMIN")
@DisplayName("Auditoria do painel — quem fez cada ação, com o resultado e sem dado pessoal")
class AuditoriaDoPainelIntegrationTest {

    static final String USUARIO = "admin.auditoria";
    private static final String INICIO_DA_LINHA = AuditoriaDoPainel.LOGGER + " - usuario=" + USUARIO + " ";
    private static final long INEXISTENTE = 999_999L;

    @Autowired private WebApplicationContext context;
    @Autowired private ServicoRepository servicoRepository;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private ProfissionalRepository profissionalRepository;
    @Autowired private AgendamentoRepository agendamentoRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    /** Linhas da auditoria escritas desde {@code inicio}. */
    private static List<String> linhasDaAuditoria(CapturedOutput saida, int inicio) {
        return saida.getAll().substring(inicio).lines().filter(l -> l.contains(AuditoriaDoPainel.LOGGER + " - ")).toList();
    }

    private MvcResult enviar(MockHttpServletRequestBuilder requisicao) throws Exception {
        return mockMvc.perform(requisicao.with(csrf())).andExpect(status().is3xxRedirection()).andReturn();
    }

    /** As 15 ações do painel que gravam dados, cada uma com um envio recusado e a linha esperada. */
    static Stream<Arguments> acoesDoPainel() {
        String id = "id=" + INEXISTENTE + " ";
        String naoEncontrado = "resultado=recusada motivo=nao-encontrado";
        String validacao = "id=- resultado=recusada motivo=validacao";
        // Agendamento válido no formulário (desde a C1 o painel valida antes), com ids que não existem
        String futuro = LocalDate.now().plusDays(4) + "T10:00";
        return Stream.of(
                Arguments.of("servico.criar", post("/web/servicos"), validacao),
                Arguments.of("servico.atualizar", post("/web/servicos/" + INEXISTENTE).param("nome", "Servico Auditoria")
                        .param("duracaoMinutos", "30").param("preco", "10.00"), id + naoEncontrado),
                Arguments.of("servico.apagar", post("/web/servicos/" + INEXISTENTE + "/deletar"), id + naoEncontrado),
                Arguments.of("profissional.criar", post("/web/profissionais"), validacao),
                Arguments.of("profissional.atualizar", post("/web/profissionais/" + INEXISTENTE)
                        .param("nome", "Prof Auditoria").param("especialidade", "Corte")
                        .param("email", "prof.auditoria.x@teste.com").param("telefone", "98999990000"), id + naoEncontrado),
                Arguments.of("profissional.apagar", post("/web/profissionais/" + INEXISTENTE + "/deletar"), id + naoEncontrado),
                Arguments.of("cliente.criar", post("/web/clientes/salvar"), validacao),
                Arguments.of("cliente.atualizar", post("/web/clientes/" + INEXISTENTE + "/atualizar")
                        .param("nome", "Cliente Auditoria").param("email", "cliente.auditoria.x@teste.com")
                        .param("telefone", "98999990000").param("cpf", "74000000099"), id + naoEncontrado),
                Arguments.of("cliente.apagar", post("/web/clientes/" + INEXISTENTE + "/deletar"), id + naoEncontrado),
                Arguments.of("cliente.gerar-link-ativacao", post("/web/clientes/" + INEXISTENTE + "/link-ativacao"),
                        id + naoEncontrado),
                Arguments.of("agendamento.criar", post("/web/agendamentos/salvar").param("clienteId", "" + INEXISTENTE)
                        .param("profissionalId", "" + INEXISTENTE).param("servicoId", "" + INEXISTENTE)
                        .param("dataHora", futuro), "id=- " + naoEncontrado),
                Arguments.of("agendamento.atualizar", post("/web/agendamentos/atualizar/" + INEXISTENTE)
                        .param("clienteId", "" + INEXISTENTE).param("profissionalId", "" + INEXISTENTE)
                        .param("servicoId", "" + INEXISTENTE).param("dataHora", futuro), id + naoEncontrado),
                Arguments.of("agendamento.mudar-status", post("/web/agendamentos/status/" + INEXISTENTE)
                        .param("novoStatus", "CONFIRMADO"), id + naoEncontrado),
                Arguments.of("agendamento.cancelar", post("/web/agendamentos/cancelar/" + INEXISTENTE), id + naoEncontrado),
                Arguments.of("agendamento.apagar", post("/web/agendamentos/deletar/" + INEXISTENTE), id + naoEncontrado));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("acoesDoPainel")
    @DisplayName("toda ação do painel que grava dados gera uma linha, inclusive recusada")
    void todaAcaoGeraUmaLinha(String acao, MockHttpServletRequestBuilder requisicao, String esperado,
                              CapturedOutput saida) throws Exception {
        int inicio = saida.getAll().length();
        mockMvc.perform(requisicao.with(csrf()));

        assertThat(linhasDaAuditoria(saida, inicio))
                .singleElement(org.assertj.core.api.InstanceOfAssertFactories.STRING)
                .endsWith(INICIO_DA_LINHA + "acao=" + acao + " " + esperado);
    }

    @Test
    @DisplayName("serviço criado: a linha traz o id novo; erro de validação na edição traz o id editado")
    void sucessoComIdNovo(CapturedOutput saida) throws Exception {
        int inicio = saida.getAll().length();
        enviar(post("/web/servicos").param("nome", "Servico Auditado").param("duracaoMinutos", "30").param("preco", "50.00"));
        Long novo = servicoRepository.findByNome("Servico Auditado").orElseThrow().getId();
        enviar(post("/web/servicos/" + novo).param("nome", "").param("duracaoMinutos", "30").param("preco", "50.00"));

        assertThat(linhasDaAuditoria(saida, inicio)).satisfiesExactly(
                l -> assertThat(l).endsWith(INICIO_DA_LINHA + "acao=servico.criar id=" + novo + " resultado=sucesso"),
                l -> assertThat(l).endsWith(INICIO_DA_LINHA + "acao=servico.atualizar id=" + novo
                        + " resultado=recusada motivo=validacao"));
    }

    @Test
    @DisplayName("cliente criado e recusado por e-mail repetido: só o id e o resultado, sem nome, e-mail nem CPF")
    void clienteSemDadoPessoal(CapturedOutput saida) throws Exception {
        int inicio = saida.getAll().length();
        enviar(post("/web/clientes/salvar").param("nome", "Joana Auditoria").param("email", "joana.auditoria@teste.com")
                .param("telefone", "98999997777").param("cpf", "74000000001"));
        Long novo = clienteRepository.findByEmail("joana.auditoria@teste.com").orElseThrow().getId();
        enviar(post("/web/clientes/salvar").param("nome", "Joana Repetida").param("email", "joana.auditoria@teste.com")
                .param("telefone", "98999997778").param("cpf", "74000000002"));

        List<String> linhas = linhasDaAuditoria(saida, inicio);
        assertThat(linhas).satisfiesExactly(
                l -> assertThat(l).endsWith(INICIO_DA_LINHA + "acao=cliente.criar id=" + novo + " resultado=sucesso"),
                l -> assertThat(l).endsWith(INICIO_DA_LINHA + "acao=cliente.criar id=- resultado=recusada motivo=regra"));
        assertThat(String.join("\n", linhas))
                .doesNotContain("Joana").doesNotContain("joana").doesNotContain("74000000001")
                .doesNotContain("74000000002").doesNotContain("98999997777");
    }

    @Test
    @DisplayName("link de ativação gerado: a linha traz o id do cliente, e o código do link não vai para o log")
    void linkDeAtivacaoSemOCodigo(CapturedOutput saida) throws Exception {
        Cliente cliente = clienteRepository.save(Cliente.builder().nome("Bia Auditoria").email("bia.auditoria@teste.com")
                .telefone("98999996666").cpf("74000000003").build());
        int inicio = saida.getAll().length();

        MvcResult resultado = enviar(post("/web/clientes/" + cliente.getId() + "/link-ativacao"));
        String link = (String) resultado.getFlashMap().get("linkAtivacao");
        String codigo = link.substring(link.indexOf("token=") + "token=".length());

        assertThat(codigo).hasSizeGreaterThan(20);
        assertThat(linhasDaAuditoria(saida, inicio)).singleElement(org.assertj.core.api.InstanceOfAssertFactories.STRING)
                .endsWith(INICIO_DA_LINHA + "acao=cliente.gerar-link-ativacao id=" + cliente.getId() + " resultado=sucesso");
        assertThat(saida.getAll().substring(inicio)).doesNotContain(codigo);
    }

    @Test
    @DisplayName("sucesso nas demais ações: cada uma registra o próprio nome e o id afetado")
    void sucessoNasDemaisAcoes(CapturedOutput saida) throws Exception {
        Cliente cliente = clienteRepository.save(Cliente.builder().nome("Cliente Fluxo Auditoria")
                .email("fluxo.auditoria@teste.com").telefone("98999992222").cpf("74000000006").build());
        Profissional profissional = profissionalRepository.save(Profissional.builder().nome("Prof Fluxo Auditoria")
                .especialidade("Corte").email("prof.fluxo.auditoria@teste.com").telefone("98999992223").build());
        Servico servico = servicoRepository.save(Servico.builder().nome("Servico Fluxo Auditoria").duracaoMinutos(30)
                .preco(new BigDecimal("30.00")).build());
        String data = LocalDate.now().plusDays(4).toString();
        int inicio = saida.getAll().length();

        enviar(post("/web/servicos/" + servico.getId()).param("nome", "Servico Fluxo Editado")
                .param("duracaoMinutos", "30").param("preco", "35.00"));
        enviar(post("/web/profissionais").param("nome", "Prof Novo Auditoria").param("especialidade", "Barba")
                .param("email", "prof.novo.auditoria@teste.com").param("telefone", "98999992224"));
        Long novoProfissional = profissionalRepository.findByEmail("prof.novo.auditoria@teste.com").orElseThrow().getId();
        enviar(post("/web/profissionais/" + novoProfissional).param("nome", "Prof Novo Editado")
                .param("especialidade", "Barba").param("email", "prof.novo.auditoria@teste.com")
                .param("telefone", "98999992224"));
        enviar(post("/web/profissionais/" + novoProfissional + "/deletar"));
        enviar(post("/web/clientes/" + cliente.getId() + "/atualizar").param("nome", "Cliente Fluxo Editado")
                .param("email", "fluxo.auditoria@teste.com").param("telefone", "98999992222").param("cpf", "74000000006"));
        enviar(post("/web/agendamentos/salvar").param("clienteId", "" + cliente.getId())
                .param("profissionalId", "" + profissional.getId()).param("servicoId", "" + servico.getId())
                .param("dataHora", data + "T10:00"));
        Long agendamento = agendamentoRepository.findByClienteId(cliente.getId()).getFirst().getId();
        enviar(post("/web/agendamentos/atualizar/" + agendamento).param("clienteId", "" + cliente.getId())
                .param("profissionalId", "" + profissional.getId()).param("servicoId", "" + servico.getId())
                .param("dataHora", data + "T11:00"));
        enviar(post("/web/agendamentos/status/" + agendamento).param("novoStatus", "CONFIRMADO"));
        enviar(post("/web/agendamentos/deletar/" + agendamento));
        enviar(post("/web/clientes/" + cliente.getId() + "/deletar"));
        enviar(post("/web/servicos/" + servico.getId() + "/deletar"));

        assertThat(linhasDaAuditoria(saida, inicio)).containsExactly(
                linhaDeSucesso(saida, "servico.atualizar", servico.getId()),
                linhaDeSucesso(saida, "profissional.criar", novoProfissional),
                linhaDeSucesso(saida, "profissional.atualizar", novoProfissional),
                linhaDeSucesso(saida, "profissional.apagar", novoProfissional),
                linhaDeSucesso(saida, "cliente.atualizar", cliente.getId()),
                linhaDeSucesso(saida, "agendamento.criar", agendamento),
                linhaDeSucesso(saida, "agendamento.atualizar", agendamento),
                linhaDeSucesso(saida, "agendamento.mudar-status", agendamento),
                linhaDeSucesso(saida, "agendamento.apagar", agendamento),
                linhaDeSucesso(saida, "cliente.apagar", cliente.getId()),
                linhaDeSucesso(saida, "servico.apagar", servico.getId()));
    }

    /** A linha capturada que termina com o sucesso esperado (o começo traz hora e thread, que variam). */
    private static String linhaDeSucesso(CapturedOutput saida, String acao, Long id) {
        String fim = INICIO_DA_LINHA + "acao=" + acao + " id=" + id + " resultado=sucesso";
        return saida.getAll().lines().filter(l -> l.endsWith(fim)).findFirst().orElse("(sem linha: " + fim + ")");
    }

    @Test
    @DisplayName("agendamento cancelado e cancelado de novo: sucesso e depois recusa pela regra, com o id")
    void agendamentoSucessoERegra(CapturedOutput saida) throws Exception {
        Cliente cliente = clienteRepository.save(Cliente.builder().nome("Cliente Agenda Auditoria")
                .email("agenda.auditoria@teste.com").telefone("98999995555").cpf("74000000004").build());
        Profissional profissional = profissionalRepository.save(Profissional.builder().nome("Prof Agenda Auditoria")
                .especialidade("Corte").email("prof.agenda.auditoria@teste.com").telefone("98999995556").build());
        Servico servico = servicoRepository.save(Servico.builder().nome("Servico Agenda Auditoria").duracaoMinutos(30)
                .preco(new BigDecimal("30.00")).build());
        LocalDateTime dataHora = LocalDateTime.now().plusDays(3).withHour(10).withMinute(0).withSecond(0).withNano(0);
        Agendamento agendamento = agendamentoRepository.save(Agendamento.builder().cliente(cliente).profissional(profissional)
                .servico(servico).dataHora(dataHora).dataHoraFim(dataHora.plusMinutes(30))
                .status(StatusAgendamento.AGENDADO).build());
        int inicio = saida.getAll().length();

        enviar(post("/web/agendamentos/cancelar/" + agendamento.getId()));
        enviar(post("/web/agendamentos/cancelar/" + agendamento.getId()));

        assertThat(linhasDaAuditoria(saida, inicio)).satisfiesExactly(
                l -> assertThat(l).endsWith(INICIO_DA_LINHA + "acao=agendamento.cancelar id=" + agendamento.getId()
                        + " resultado=sucesso"),
                l -> assertThat(l).endsWith(INICIO_DA_LINHA + "acao=agendamento.cancelar id=" + agendamento.getId()
                        + " resultado=recusada motivo=regra"));
    }
}
