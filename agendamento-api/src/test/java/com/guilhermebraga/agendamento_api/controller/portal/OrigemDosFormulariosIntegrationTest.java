package com.guilhermebraga.agendamento_api.controller.portal;

import com.guilhermebraga.agendamento_api.entity.Cliente;
import com.guilhermebraga.agendamento_api.repository.ClienteRepository;
import com.guilhermebraga.agendamento_api.service.AtivacaoPortalService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static com.guilhermebraga.agendamento_api.controller.portal.CadastroAbertoNosTestes.cadastroAberto;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Formulários do painel e do portal com o cabeçalho {@code Origin} que o navegador manda (T11).
 * <p>
 * A página de ativação usa {@code Referrer-Policy: no-referrer} (o código do link não vaza), e com
 * essa política o Chrome manda {@code Origin: null} no POST do formulário. Enquanto a cadeia web
 * herdava o CORS da API, esse POST recebia 403 "Invalid CORS request" e o cliente não conseguia
 * criar a senha. O MockMvc não manda {@code Origin} sozinho, e por isso os testes antigos não pegaram.
 * <p>
 * O token CSRF é o da página ({@link TokenCsrfDaPagina}), como o navegador enviaria.
 */
@SpringBootTest
@Transactional
@DisplayName("Formulários do painel e do portal com o cabeçalho Origin do navegador")
class OrigemDosFormulariosIntegrationTest {

    /** {@code Origin} que o Chrome manda quando a página usa {@code Referrer-Policy: no-referrer}. */
    private static final String ORIGEM_NULA = "null";

    /** O próprio site no MockMvc (http://localhost, porta 80). */
    private static final String MESMO_SITE = "http://localhost";

    @Autowired private WebApplicationContext context;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private AtivacaoPortalService ativacaoPortalService;
    @Autowired private PasswordEncoder passwordEncoder;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private Cliente cliente(String email, String cpf, String senha) {
        return clienteRepository.save(Cliente.builder().nome("Bruna Origem Lima").email(email)
                .telefone("98999997777").cpf(cpf).senha(senha == null ? null : passwordEncoder.encode(senha)).build());
    }

    /** Abre a página do formulário nesta sessão e devolve o token CSRF que veio nela. */
    private String csrfDaPagina(MockHttpSession sessao, MockHttpServletRequestBuilder pagina) throws Exception {
        return TokenCsrfDaPagina.de(mockMvc.perform(pagina.session(sessao)).andExpect(status().isOk()).andReturn());
    }

    private static MockHttpServletRequestBuilder comOrigem(MockHttpServletRequestBuilder requisicao, String origem) {
        return origem == null ? requisicao : requisicao.header(HttpHeaders.ORIGIN, origem);
    }

    /** Abre o link de ativação, cria a senha com {@code Origin: null} e confere que o cliente entrou. */
    private void criarSenhaPeloLink(Cliente cliente, String novaSenha) throws Exception {
        String codigo = ativacaoPortalService.gerarLink(cliente.getId()).codigo();
        MockHttpSession sessao = new MockHttpSession();
        String csrf = csrfDaPagina(sessao, get("/portal/ativar").param("token", codigo));

        mockMvc.perform(post("/portal/ativar").session(sessao)
                        .header(HttpHeaders.ORIGIN, ORIGEM_NULA)
                        .param("_csrf", csrf).param("token", codigo)
                        .param("senha", novaSenha).param("confirmarSenha", novaSenha))
                .andExpect(redirectedUrl("/portal"))
                .andExpect(flash().attribute("mensagemSucesso", containsString("Senha criada")));

        assertThat(((Cliente) sessao.getAttribute("clienteLogado")).getId())
                .as("o cliente entra logado no portal").isEqualTo(cliente.getId());
        assertThat(passwordEncoder.matches(novaSenha, clienteRepository.findById(cliente.getId()).orElseThrow().getSenha()))
                .as("a senha nova foi gravada").isTrue();
    }

    @Nested
    @DisplayName("Link de ativação (página com Referrer-Policy: no-referrer, o navegador manda Origin: null)")
    class LinkDeAtivacao {

        @Test
        @DisplayName("ativação: com Origin: null, token CSRF da página e senhas iguais, cria a senha e entra (antes: 403)")
        void ativacaoComOrigemNula() throws Exception {
            criarSenhaPeloLink(cliente("bruna.ativacao@teste.com", "31122233396", null), "minhasenha");
        }

        @Test
        @DisplayName("redefinição de senha: o mesmo fluxo com Origin: null troca a senha e entra")
        void redefinicaoComOrigemNula() throws Exception {
            Cliente comSenha = cliente("bruna.redefinicao@teste.com", "31122233397", "senhaantiga");

            criarSenhaPeloLink(comSenha, "senhanova1");

            assertThat(passwordEncoder.matches("senhaantiga",
                    clienteRepository.findById(comSenha.getId()).orElseThrow().getSenha()))
                    .as("a senha antiga deixa de valer").isFalse();
        }

        @Test
        @DisplayName("com Origin: null, o POST sem o token CSRF continua recusado (volta ao portal com sessão expirada)")
        void origemNulaSemCsrf() throws Exception {
            Cliente semSenha = cliente("bruna.semcsrf@teste.com", "31122233398", null);
            String codigo = ativacaoPortalService.gerarLink(semSenha.getId()).codigo();

            // Falha de CSRF no portal redireciona com aviso (SecurityConfig.tratarAcessoNegado), não grava nada
            mockMvc.perform(post("/portal/ativar").header(HttpHeaders.ORIGIN, ORIGEM_NULA)
                            .param("token", codigo).param("senha", "minhasenha").param("confirmarSenha", "minhasenha"))
                    .andExpect(redirectedUrl("/portal?sessaoExpirada"));

            assertThat(clienteRepository.findById(semSenha.getId()).orElseThrow().getSenha()).isNull();
        }
    }

    @Nested
    @DisplayName("Outros formulários, com Origin do próprio site e sem Origin")
    class OutrosFormularios {

        @ParameterizedTest(name = "Origin: {0}")
        @NullSource
        @ValueSource(strings = MESMO_SITE)
        @DisplayName("login do painel entra e vai para o dashboard")
        void loginDoPainel(String origem) throws Exception {
            MockHttpSession sessao = new MockHttpSession();
            String csrf = csrfDaPagina(sessao, get("/web/login"));

            mockMvc.perform(comOrigem(post("/web/login"), origem).session(sessao)
                            .param("_csrf", csrf).param("username", "admin").param("password", "admin123"))
                    .andExpect(redirectedUrl("/dashboard"));
        }

        @ParameterizedTest(name = "Origin: {0}")
        @NullSource
        @ValueSource(strings = MESMO_SITE)
        @DisplayName("login do portal entra")
        void loginDoPortal(String origem) throws Exception {
            cliente("bruna.login@teste.com", "31122233399", "senha123");
            MockHttpSession sessao = new MockHttpSession();
            String csrf = csrfDaPagina(sessao, get("/portal"));

            mockMvc.perform(comOrigem(post("/portal/login"), origem).session(sessao)
                            .param("_csrf", csrf).param("email", "bruna.login@teste.com").param("senha", "senha123"))
                    .andExpect(redirectedUrl("/portal"))
                    .andExpect(flash().attribute("mensagemSucesso", containsString("Bem-vindo")));

            assertThat(sessao.getAttribute("clienteLogado")).isNotNull();
        }

        @ParameterizedTest(name = "Origin: {0}")
        @NullSource
        @ValueSource(strings = MESMO_SITE)
        @DisplayName("cadastro do portal cria o cliente e entra")
        void cadastroDoPortal(String origem) throws Exception {
            MockHttpSession sessao = new MockHttpSession();
            String csrf = csrfDaPagina(sessao, get("/portal/cadastro"));

            mockMvc.perform(comOrigem(post("/portal/cadastro").with(cadastroAberto()), origem).session(sessao)
                            .param("_csrf", csrf).param("nome", "Bruna Cadastro Lima")
                            .param("email", "bruna.cadastro@teste.com").param("telefone", "98999996666")
                            .param("cpf", "31122233390").param("senha", "senha123").param("confirmarSenha", "senha123"))
                    .andExpect(redirectedUrl("/portal"))
                    .andExpect(flash().attribute("mensagemSucesso", containsString("Cadastro realizado")));

            assertThat(clienteRepository.findByCpf("31122233390")).isPresent();
        }
    }
}
