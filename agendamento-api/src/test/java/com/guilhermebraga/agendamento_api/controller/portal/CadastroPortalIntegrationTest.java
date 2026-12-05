package com.guilhermebraga.agendamento_api.controller.portal;

import com.guilhermebraga.agendamento_api.entity.Cliente;
import com.guilhermebraga.agendamento_api.repository.ClienteRepository;
import com.guilhermebraga.agendamento_api.service.ClienteService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static com.guilhermebraga.agendamento_api.controller.portal.CadastroAbertoNosTestes.cadastroAberto;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Cadastro público do portal com e-mail ou CPF já existente: a mesma mensagem genérica nos dois
 * casos, sem repetir o dado digitado (evita enumeração de clientes). A API administrativa e o
 * painel, autenticados, continuam dizendo qual dado conflitou.
 * Cada envio ao portal usa um IP próprio para não somar no limite de cadastro de outros testes.
 */
@SpringBootTest
@Transactional
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Cadastro do portal — e-mail ou CPF já existente sem revelar o dado")
class CadastroPortalIntegrationTest {

    private static final String EMAIL_EXISTENTE = "existente.portal@teste.com";
    private static final String CPF_EXISTENTE = "70000000077";

    @Autowired private WebApplicationContext context;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        clienteRepository.save(Cliente.builder().nome("Cliente Existente").email(EMAIL_EXISTENTE)
                .telefone("98999990000").cpf(CPF_EXISTENTE).senha(passwordEncoder.encode("senha123")).build());
    }

    private static RequestPostProcessor ip(String endereco) {
        return requisicao -> {
            requisicao.setRemoteAddr(endereco);
            return requisicao;
        };
    }

    private ResultActions cadastroNoPortal(String endereco, String email, String cpf, MockHttpSession sessao)
            throws Exception {
        return mockMvc.perform(post("/portal/cadastro").with(cadastroAberto()).with(csrf()).with(ip(endereco)).session(sessao)
                .param("nome", "Pessoa Tentando").param("email", email)
                .param("telefone", "98999991111").param("cpf", cpf)
                .param("senha", "senha123").param("confirmarSenha", "senha123"));
    }

    @Test
    @DisplayName("portal: e-mail já cadastrado mostra a mensagem genérica, sem o e-mail nem o CPF, e não cria nem loga ninguém")
    void emailDuplicadoNoPortal(CapturedOutput saida) throws Exception {
        int inicioDoLog = saida.getAll().length();
        MockHttpSession sessao = new MockHttpSession();
        cadastroNoPortal("10.2.0.1", EMAIL_EXISTENTE, "70000000088", sessao)
                .andExpect(status().isOk())
                .andExpect(view().name("portal/cadastro"))
                .andExpect(model().attribute("mensagemErro", ClienteService.CADASTRO_RECUSADO_NO_PORTAL))
                .andExpect(content().string(containsString(ClienteService.CADASTRO_RECUSADO_NO_PORTAL)))
                .andExpect(content().string(not(containsString(EMAIL_EXISTENTE))))
                .andExpect(content().string(not(containsString("70000000088"))))
                .andExpect(content().string(not(containsString("Já existe"))));

        assertThat(sessao.getAttribute("clienteLogado")).as("recusado não entra").isNull();
        assertThat(clienteRepository.findByCpf("70000000088")).isEmpty();
        assertThat(saida.getAll().substring(inicioDoLog))
                .contains("Cadastro pelo portal recusado — e-mail já cadastrado: e***@teste.com")
                .doesNotContain(EMAIL_EXISTENTE);
    }

    @Test
    @DisplayName("portal: CPF já cadastrado mostra a mesma mensagem, sem o CPF nem o e-mail; o log registra com o CPF mascarado")
    void cpfDuplicadoNoPortal(CapturedOutput saida) throws Exception {
        // Só o log deste teste (os outros também passam pelo cadastro)
        int inicioDoLog = saida.getAll().length();
        MockHttpSession sessao = new MockHttpSession();
        cadastroNoPortal("10.2.0.2", "novo.portal@teste.com", CPF_EXISTENTE, sessao)
                .andExpect(status().isOk())
                .andExpect(view().name("portal/cadastro"))
                .andExpect(model().attribute("mensagemErro", ClienteService.CADASTRO_RECUSADO_NO_PORTAL))
                .andExpect(content().string(containsString(ClienteService.CADASTRO_RECUSADO_NO_PORTAL)))
                .andExpect(content().string(not(containsString(CPF_EXISTENTE))))
                .andExpect(content().string(not(containsString("novo.portal@teste.com"))))
                .andExpect(content().string(not(containsString("Já existe"))));

        assertThat(sessao.getAttribute("clienteLogado")).as("recusado não entra").isNull();
        assertThat(clienteRepository.findByEmail("novo.portal@teste.com")).isEmpty();
        assertThat(saida.getAll().substring(inicioDoLog))
                .contains("Cadastro pelo portal recusado — CPF já cadastrado: *********77")
                .doesNotContain(CPF_EXISTENTE);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("API administrativa: POST /api/v1/clientes duplicado continua com a mensagem atual (409)")
    void apiContinuaComMensagemAtual() throws Exception {
        mockMvc.perform(post("/api/v1/clientes").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nome":"Outro Cliente","email":"%s","telefone":"98999992222","cpf":"70000000099"}
                                """.formatted(EMAIL_EXISTENTE)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.mensagem").value("Já existe um cliente cadastrado com o e-mail: " + EMAIL_EXISTENTE));
        mockMvc.perform(post("/api/v1/clientes").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nome":"Outro Cliente","email":"outro.api@teste.com","telefone":"98999992222","cpf":"%s"}
                                """.formatted(CPF_EXISTENTE)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.mensagem").value("Já existe um cliente cadastrado com o CPF: " + CPF_EXISTENTE));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("painel: cadastro duplicado em /web/clientes continua com a mensagem atual")
    void painelContinuaComMensagemAtual() throws Exception {
        mockMvc.perform(post("/web/clientes/salvar").with(csrf())
                        .param("nome", "Outro Cliente").param("email", EMAIL_EXISTENTE)
                        .param("telefone", "98999993333").param("cpf", "70000000066"))
                .andExpect(redirectedUrl("/web/clientes"))
                .andExpect(flash().attribute("mensagemErro", "Já existe um cliente cadastrado com o e-mail: " + EMAIL_EXISTENTE));
        mockMvc.perform(post("/web/clientes/salvar").with(csrf())
                        .param("nome", "Outro Cliente").param("email", "outro.painel@teste.com")
                        .param("telefone", "98999993333").param("cpf", CPF_EXISTENTE))
                .andExpect(redirectedUrl("/web/clientes"))
                .andExpect(flash().attribute("mensagemErro", "Já existe um cliente cadastrado com o CPF: " + CPF_EXISTENTE));
    }
}
