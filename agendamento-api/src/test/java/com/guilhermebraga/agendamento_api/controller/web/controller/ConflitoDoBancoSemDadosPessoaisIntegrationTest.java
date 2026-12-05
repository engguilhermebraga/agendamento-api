package com.guilhermebraga.agendamento_api.controller.web.controller;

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

import java.sql.SQLIntegrityConstraintViolationException;

import static com.guilhermebraga.agendamento_api.controller.portal.CadastroAbertoNosTestes.cadastroAberto;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Dois cadastros com o mesmo e-mail ou CPF ao mesmo tempo passam os dois pela checagem do service,
 * e o banco recusa o segundo. A mensagem do banco traz o valor duplicado
 * ({@code Duplicate entry '70000000055' for key ...}). Antes, o painel gravava essa exceção inteira
 * no log (ERROR com stack trace) e o portal a deixava estourar até o log do servidor.
 * <p>
 * O service é simulado para lançar a exceção do banco, como numa corrida real. Confere: a tela mostra
 * uma mensagem genérica, e o log registra o tipo do erro, sem o CPF nem o e-mail.
 */
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Banco recusando cadastro duplicado (corrida): painel e portal sem o valor duplicado no log")
class ConflitoDoBancoSemDadosPessoaisIntegrationTest {

    private static final String CPF = "70000000055";
    private static final String EMAIL = "corrida.log@teste.com";

    @Autowired private WebApplicationContext context;
    @MockitoBean private ClienteService clienteService;
    @MockitoBean private ProfissionalService profissionalService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    /** A exceção como o Spring traduz a recusa do MySQL: o valor duplicado na mensagem e na causa. */
    private static DataIntegrityViolationException recusaDoBanco(String valor) {
        String mensagem = "Duplicate entry '" + valor + "' for key 'uk_valor'";
        return new DataIntegrityViolationException("could not execute statement [" + mensagem + "]",
                new SQLIntegrityConstraintViolationException(mensagem));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("painel, cliente novo e edição: mensagem genérica; o log tem o tipo do erro, sem o CPF")
    void clienteNoPainel(CapturedOutput saida) throws Exception {
        when(clienteService.criar(any())).thenThrow(recusaDoBanco(CPF));
        when(clienteService.atualizar(anyLong(), any())).thenThrow(recusaDoBanco(CPF));
        int inicio = saida.getAll().length();

        mockMvc.perform(post("/web/clientes/salvar").with(csrf())
                        .param("nome", "Cliente Corrida").param("email", EMAIL)
                        .param("telefone", "98999993333").param("cpf", CPF))
                .andExpect(redirectedUrl("/web/clientes"))
                .andExpect(flash().attribute("mensagemErro", AcaoDoPainel.MENSAGEM_CONFLITO));
        mockMvc.perform(post("/web/clientes/{id}/atualizar", 1L).with(csrf())
                        .param("nome", "Cliente Corrida").param("email", EMAIL)
                        .param("telefone", "98999993333").param("cpf", CPF))
                .andExpect(redirectedUrl("/web/clientes"))
                .andExpect(flash().attribute("mensagemErro", AcaoDoPainel.MENSAGEM_CONFLITO));

        assertThat(saida.getAll().substring(inicio))
                .contains("Violação de integridade no painel (SQLIntegrityConstraintViolationException)")
                .doesNotContain(CPF).doesNotContain("Duplicate entry");
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("painel, profissional novo (AcaoDoPainel): mensagem genérica; o log fica sem o e-mail")
    void profissionalNoPainel(CapturedOutput saida) throws Exception {
        when(profissionalService.criar(any())).thenThrow(recusaDoBanco(EMAIL));
        int inicio = saida.getAll().length();

        mockMvc.perform(post("/web/profissionais").with(csrf())
                        .param("nome", "Profissional Corrida").param("especialidade", "Fisioterapia")
                        .param("email", EMAIL).param("telefone", "98999994444"))
                .andExpect(redirectedUrl("/web/profissionais"))
                .andExpect(flash().attribute("mensagemErro", AcaoDoPainel.MENSAGEM_CONFLITO));

        assertThat(saida.getAll().substring(inicio))
                .contains("Violação de integridade no painel (SQLIntegrityConstraintViolationException)")
                .doesNotContain(EMAIL).doesNotContain("Duplicate entry");
    }

    @Test
    @DisplayName("portal: a mesma resposta do duplicado, sem erro 500; o log fica sem o CPF")
    void cadastroNoPortal(CapturedOutput saida) throws Exception {
        when(clienteService.criarPeloPortal(anyString(), anyString(), anyString(), anyString(), anyString()))
                .thenThrow(recusaDoBanco(CPF));
        int inicio = saida.getAll().length();

        mockMvc.perform(post("/portal/cadastro").with(cadastroAberto()).with(csrf())
                        .with(requisicao -> {
                            requisicao.setRemoteAddr("10.9.0.1");
                            return requisicao;
                        })
                        .param("nome", "Pessoa Corrida").param("email", EMAIL)
                        .param("telefone", "98999995555").param("cpf", CPF)
                        .param("senha", "senha123").param("confirmarSenha", "senha123"))
                .andExpect(status().isOk())
                .andExpect(view().name("portal/cadastro"))
                .andExpect(model().attribute("mensagemErro", ClienteService.CADASTRO_RECUSADO_NO_PORTAL));

        assertThat(saida.getAll().substring(inicio))
                .contains("Cadastro pelo portal recusado pelo banco (SQLIntegrityConstraintViolationException)")
                .doesNotContain(CPF).doesNotContain(EMAIL).doesNotContain("Duplicate entry");
    }
}
