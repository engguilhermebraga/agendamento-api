package com.guilhermebraga.agendamento_api.controller.portal;

import com.guilhermebraga.agendamento_api.entity.Cliente;
import com.guilhermebraga.agendamento_api.repository.ClienteRepository;
import com.guilhermebraga.agendamento_api.service.AtivacaoPortalService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Limite de tentativas nas páginas públicas do portal, com limites baixos só neste contexto.
 * Os contadores vivem enquanto o contexto existe: cada teste usa IPs e e-mails próprios.
 */
@SpringBootTest
@Transactional
@TestPropertySource(properties = {
        "agendamento.limite.login-ip=3/15m",
        "agendamento.limite.login-email=4/1h",
        "agendamento.limite.cadastro-ip=2/1h",
        "agendamento.limite.ativacao-ip=2/15m"
})
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Limite de tentativas do portal — login, cadastro e ativação")
class LimiteDeTentativasIntegrationTest {

    private static final String SENHA = "certa123";

    @Autowired private WebApplicationContext context;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private AtivacaoPortalService ativacaoPortalService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private static RequestPostProcessor ip(String endereco) {
        return requisicao -> {
            requisicao.setRemoteAddr(endereco);
            return requisicao;
        };
    }

    private Cliente cliente(String email, String cpf) {
        return clienteRepository.save(Cliente.builder().nome("Cliente Limite").email(email)
                .telefone("98999990000").cpf(cpf).senha(passwordEncoder.encode(SENHA)).build());
    }

    private ResultActions login(String endereco, String email, String senha, MockHttpSession sessao) throws Exception {
        return mockMvc.perform(post("/portal/login").with(csrf()).with(ip(endereco)).session(sessao)
                .param("email", email).param("senha", senha));
    }

    private ResultActions login(String endereco, String email, String senha) throws Exception {
        return login(endereco, email, senha, new MockHttpSession());
    }

    @Test
    @DisplayName("3 senhas erradas no mesmo IP: a 4ª tentativa recebe 429, mesmo com a senha certa; outro IP entra")
    void loginBloqueiaPorIp() throws Exception {
        cliente("limite.ip@teste.com", "10000000001");
        for (int i = 0; i < 3; i++) {
            login("10.1.0.1", "limite.ip@teste.com", "errada")
                    .andExpect(flash().attribute("mensagemErro", "E-mail ou senha inválidos."));
        }

        MockHttpSession sessao = new MockHttpSession();
        login("10.1.0.1", "limite.ip@teste.com", SENHA, sessao)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(content().string(containsString("Muitas tentativas. Tente de novo em 15 minutos.")));
        assertThat(sessao.getAttribute("clienteLogado")).as("bloqueado não entra").isNull();

        login("10.1.0.2", "limite.ip@teste.com", SENHA).andExpect(redirectedUrl("/portal"))
                .andExpect(flash().attribute("mensagemSucesso", containsString("Bem-vindo")));
    }

    /** Login como o navegador faz: abre a página nesta sessão e envia o token do formulário dela (sem {@code csrf()}). */
    private ResultActions loginPelaPagina(String endereco, String email, String senha, MockHttpSession sessao)
            throws Exception {
        String token = TokenCsrfDaPagina.de(mockMvc.perform(get("/portal").session(sessao)).andReturn());
        return mockMvc.perform(post("/portal/login").with(ip(endereco)).session(sessao).param("_csrf", token)
                .param("email", email).param("senha", senha));
    }

    @Test
    @DisplayName("login barrado pelo limite não troca o token CSRF: o formulário da página seguinte ainda é aceito")
    void limiteNaoPrendeOTokenCsrf() throws Exception {
        cliente("limite.csrf@teste.com", "10000000091");
        MockHttpSession sessao = new MockHttpSession();
        for (int i = 0; i < 3; i++) {
            loginPelaPagina("10.1.9.1", "limite.csrf@teste.com", "errada", sessao)
                    .andExpect(flash().attribute("mensagemErro", "E-mail ou senha inválidos."));
        }
        MvcResult barrado = loginPelaPagina("10.1.9.1", "limite.csrf@teste.com", SENHA, sessao)
                .andExpect(status().isTooManyRequests())
                .andReturn();

        // A página do 429 já traz o formulário. Enviado do mesmo IP, passa do CSRF (não volta como sessão
        // expirada) e para só no limite
        String daPaginaSeguinte = TokenCsrfDaPagina.de(barrado);
        mockMvc.perform(post("/portal/login").with(ip("10.1.9.1")).session(sessao).param("_csrf", daPaginaSeguinte)
                        .param("email", "limite.csrf@teste.com").param("senha", SENHA))
                .andExpect(status().isTooManyRequests());

        // O mesmo navegador, saindo por outro IP (ex.: trocou do 4G para o Wi-Fi), entra com esse formulário
        mockMvc.perform(post("/portal/login").with(ip("10.1.9.2")).session(sessao).param("_csrf", daPaginaSeguinte)
                        .param("email", "limite.csrf@teste.com").param("senha", SENHA))
                .andExpect(redirectedUrl("/portal"))
                .andExpect(flash().attribute("mensagemSucesso", containsString("Bem-vindo")));
        assertThat(sessao.getAttribute("clienteLogado")).isNotNull();
    }

    @Test
    @DisplayName("login com a senha certa não conta no limite do IP")
    void loginCertoNaoConta() throws Exception {
        cliente("limite.certo@teste.com", "10000000002");
        for (int i = 0; i < 6; i++) {
            MockHttpSession sessao = new MockHttpSession();
            login("10.1.1.1", "limite.certo@teste.com", SENHA, sessao).andExpect(redirectedUrl("/portal"));
            assertThat(sessao.getAttribute("clienteLogado")).isNotNull();
        }
    }

    @Test
    @DisplayName("4 senhas erradas no mesmo e-mail, de IPs diferentes, bloqueiam o e-mail para esses IPs; o dono entra de um IP limpo; o log nunca mostra o e-mail")
    void loginBloqueiaPorEmail(CapturedOutput saida) throws Exception {
        cliente("limite.email@teste.com", "10000000003");
        for (int i = 0; i < 4; i++) {
            login("10.1.2." + i, "limite.email@teste.com", "errada")
                    .andExpect(flash().attribute("mensagemErro", "E-mail ou senha inválidos."));
        }
        // IP que já errou não entra nem com a senha certa
        login("10.1.2.0", "limite.email@teste.com", SENHA).andExpect(status().isTooManyRequests());

        // O dono, de um IP sem erros, ainda entra: ninguém tranca a conta de outro
        MockHttpSession sessao = new MockHttpSession();
        login("10.1.2.50", "limite.email@teste.com", SENHA, sessao).andExpect(redirectedUrl("/portal"));
        assertThat(sessao.getAttribute("clienteLogado")).isNotNull();

        assertThat(saida.getAll()).contains("login do portal por e-mail").doesNotContain("limite.email@teste.com");
    }

    private ResultActions cadastro(String endereco, String email, String cpf, String senha) throws Exception {
        return mockMvc.perform(post("/portal/cadastro").with(cadastroAberto()).with(csrf()).with(ip(endereco))
                .param("nome", "Pessoa Cadastro").param("email", email)
                .param("telefone", "98999990000").param("cpf", cpf)
                .param("senha", senha).param("confirmarSenha", senha));
    }

    @Test
    @DisplayName("cadastro: erro de digitação não conta; 2 envios que chegam ao banco por IP, o 3º recebe 429 sem criar nada; outro IP cadastra")
    void cadastroPorIp() throws Exception {
        cliente("ja.existe@teste.com", "10000000005");
        for (int i = 0; i < 4; i++) {
            cadastro("10.1.3.1", "digitou" + i + "@teste.com", "1000000001" + i, "123")
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("pelo menos 6 caracteres")));
        }
        // Recusado por e-mail e recusado por CPF já existente: os dois contam
        cadastro("10.1.3.1", "ja.existe@teste.com", "10000000020", "senha123")
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Não foi possível concluir o cadastro")));
        cadastro("10.1.3.1", "cpf.repetido@teste.com", "10000000005", "senha123")
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Não foi possível concluir o cadastro")));
        assertThat(clienteRepository.findByEmail("cpf.repetido@teste.com")).isEmpty();
        cadastro("10.1.3.1", "robo9@teste.com", "10000000019", "senha123")
                .andExpect(status().isTooManyRequests())
                .andExpect(content().string(containsString("Muitas tentativas")));
        assertThat(clienteRepository.findByEmail("robo9@teste.com")).isEmpty();

        cadastro("10.1.3.2", "real@teste.com", "10000000030", "senha123").andExpect(redirectedUrl("/portal"));
        assertThat(clienteRepository.findByEmail("real@teste.com")).isPresent();
    }

    @Test
    @DisplayName("ativação: 2 links inválidos por IP, o 3º acesso recebe 429; links válidos não contam")
    void ativacaoPorIp() throws Exception {
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(get("/portal/ativar").with(ip("10.1.4.1")).param("token", "chute" + i))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("inválido")));
        }
        mockMvc.perform(post("/portal/ativar").with(csrf()).with(ip("10.1.4.1")).param("token", "chute3")
                        .param("senha", "senha123").param("confirmarSenha", "senha123"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(content().string(containsString("Muitas tentativas")))
                .andExpect(content().string(not(containsString("Criar senha e entrar"))));

        Cliente semSenha = clienteRepository.save(Cliente.builder().nome("Ana Limite").email("ana.limite@teste.com")
                .telefone("98999990000").cpf("10000000004").build());
        String codigo = ativacaoPortalService.gerarLink(semSenha.getId()).codigo();
        for (int i = 0; i < 4; i++) {
            mockMvc.perform(get("/portal/ativar").with(ip("10.1.4.2")).param("token", codigo))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Criar senha e entrar")));
        }
    }
}
