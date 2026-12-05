package com.guilhermebraga.agendamento_api.controller.web.controller;

import com.guilhermebraga.agendamento_api.config.LinkDoPortal;
import com.guilhermebraga.agendamento_api.service.AgendamentoService;
import com.guilhermebraga.agendamento_api.service.AtivacaoPortalService;
import com.guilhermebraga.agendamento_api.service.ClienteService;
import com.guilhermebraga.agendamento_api.service.ProfissionalService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

/**
 * Auditoria do painel quando o service falha (simulado): conflito do banco e erro inesperado, inclusive
 * ao gerar o link de ativação.
 */
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
@WithMockUser(username = "admin.falhas", roles = "ADMIN")
@DisplayName("Auditoria do painel — conflito do banco e erro inesperado, sem o texto da exceção")
class AuditoriaComFalhaNoServicoIntegrationTest {

    private static final String INICIO_DA_LINHA = AuditoriaDoPainel.LOGGER + " - usuario=admin.falhas ";

    @Autowired private WebApplicationContext context;
    @MockitoBean private ClienteService clienteService;
    @MockitoBean private ProfissionalService profissionalService;
    @MockitoBean private AtivacaoPortalService ativacaoPortalService;
    @MockitoBean private LinkDoPortal linkDoPortal;
    @MockitoBean private AgendamentoService agendamentoService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private static List<String> linhasDaAuditoria(CapturedOutput saida, int inicio) {
        return saida.getAll().substring(inicio).lines().filter(l -> l.contains(AuditoriaDoPainel.LOGGER + " - ")).toList();
    }

    @Test
    @DisplayName("banco recusa o cliente (duplicado): recusada por conflito, sem o valor duplicado na linha")
    void conflito(CapturedOutput saida) throws Exception {
        when(clienteService.criar(any())).thenThrow(
                new DataIntegrityViolationException("Duplicate entry '74000000055' for key 'uk_cpf'"));
        int inicio = saida.getAll().length();

        mockMvc.perform(post("/web/clientes/salvar").with(csrf()).param("nome", "Pessoa Conflito")
                        .param("email", "conflito.auditoria@teste.com").param("telefone", "98999994444")
                        .param("cpf", "74000000055"))
                .andExpect(redirectedUrl("/web/clientes"));

        assertThat(linhasDaAuditoria(saida, inicio)).singleElement(org.assertj.core.api.InstanceOfAssertFactories.STRING)
                .endsWith(INICIO_DA_LINHA + "acao=cliente.criar id=- resultado=recusada motivo=conflito")
                .doesNotContain("74000000055").doesNotContain("conflito.auditoria");
    }

    @Test
    @DisplayName("erro inesperado ao apagar: resultado=erro, sem a mensagem interna da exceção na linha")
    void erroInesperado(CapturedOutput saida) throws Exception {
        doThrow(new IllegalStateException("falha interna na tabela profissional"))
                .when(profissionalService).deletar(5L);
        int inicio = saida.getAll().length();

        mockMvc.perform(post("/web/profissionais/5/deletar").with(csrf()))
                .andExpect(redirectedUrl("/web/profissionais"));

        assertThat(linhasDaAuditoria(saida, inicio)).singleElement(org.assertj.core.api.InstanceOfAssertFactories.STRING)
                .endsWith(INICIO_DA_LINHA + "acao=profissional.apagar id=5 resultado=erro")
                .doesNotContain("falha interna");
    }

    @Test
    @DisplayName("erro inesperado ao gerar o link: resultado=erro e o erro segue para a página de erro, como antes")
    void erroInesperadoNoLink(CapturedOutput saida) {
        when(ativacaoPortalService.gerarLink(8L)).thenThrow(new IllegalStateException("falha interna no token"));
        int inicio = saida.getAll().length();

        assertThatThrownBy(() -> mockMvc.perform(post("/web/clientes/8/link-ativacao").with(csrf())))
                .hasRootCauseInstanceOf(IllegalStateException.class);

        assertThat(linhasDaAuditoria(saida, inicio)).singleElement(org.assertj.core.api.InstanceOfAssertFactories.STRING)
                .endsWith(INICIO_DA_LINHA + "acao=cliente.gerar-link-ativacao id=8 resultado=erro")
                .doesNotContain("falha interna");
    }

    @Test
    @DisplayName("link gravado e falha só ao montar a tela: fica a linha de sucesso, sem uma segunda de erro")
    void falhaDepoisDeGravarOLink(CapturedOutput saida) {
        when(ativacaoPortalService.gerarLink(9L)).thenReturn(new AtivacaoPortalService.LinkGerado(
                "codigo-do-teste", LocalDateTime.now().plusDays(1), false));
        when(linkDoPortal.ativacao(any())).thenThrow(new IllegalArgumentException("host inválido"));
        int inicio = saida.getAll().length();

        assertThatThrownBy(() -> mockMvc.perform(post("/web/clientes/9/link-ativacao").with(csrf())))
                .hasRootCauseInstanceOf(IllegalArgumentException.class);

        assertThat(linhasDaAuditoria(saida, inicio)).singleElement(org.assertj.core.api.InstanceOfAssertFactories.STRING)
                .endsWith(INICIO_DA_LINHA + "acao=cliente.gerar-link-ativacao id=9 resultado=sucesso");
    }

    @Test
    @DisplayName("edição de agendamento com campo vazio e falha inesperada ao conferir o registro: volta à lista e audita o erro")
    void falhaAoConferirAgendamentoNaEdicao(CapturedOutput saida) throws Exception {
        when(agendamentoService.buscarPorId(4L)).thenThrow(new IllegalStateException("banco fora"));
        int inicio = saida.getAll().length();

        mockMvc.perform(post("/web/agendamentos/atualizar/4").with(csrf()).param("clienteId", "1"))
                .andExpect(redirectedUrl("/web/agendamentos/listar"))
                .andExpect(flash().attribute("mensagemErro", "Erro inesperado. Tente novamente."));

        assertThat(linhasDaAuditoria(saida, inicio)).singleElement(org.assertj.core.api.InstanceOfAssertFactories.STRING)
                .endsWith(INICIO_DA_LINHA + "acao=agendamento.atualizar id=4 resultado=erro")
                .doesNotContain("banco fora");
    }
}
