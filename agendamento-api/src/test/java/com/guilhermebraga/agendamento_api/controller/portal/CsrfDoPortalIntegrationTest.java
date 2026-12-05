package com.guilhermebraga.agendamento_api.controller.portal;

import com.guilhermebraga.agendamento_api.entity.Cliente;
import com.guilhermebraga.agendamento_api.repository.ClienteRepository;
import com.guilhermebraga.agendamento_api.service.AtivacaoPortalService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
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
 * O token CSRF é trocado quando a sessão do portal muda de dono (login, cadastro, ativação e logout):
 * um formulário aberto antes e enviado depois é recusado; uma página carregada depois funciona.
 * <p>
 * Tudo com sessão real e o token lido do HTML ({@link TokenCsrfDaPagina}), sem o {@code csrf()} do
 * spring-security-test, que aceitaria qualquer envio e esconderia a troca.
 * <p>
 * Contexto Spring novo para esta classe: o {@code csrf()} usado em outras classes troca o repositório
 * do {@code CsrfFilter} no contexto em cache. Num contexto compartilhado, estes testes não provariam
 * que o filtro e a {@code TrocaDeDonoDaSessao} usam o mesmo bean {@code csrfTokenRepository}.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
@Transactional
@DisplayName("CSRF do portal — token novo quando a sessão muda de dono")
class CsrfDoPortalIntegrationTest {

    private static final String SENHA = "senha123";
    private static final String SESSAO_EXPIRADA = "/portal?sessaoExpirada";

    @Autowired private WebApplicationContext context;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private AtivacaoPortalService ativacaoPortalService;

    private MockMvc mockMvc;
    private MockHttpSession sessao;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        sessao = new MockHttpSession();
    }

    private Cliente clienteComSenha(String email, String cpf) {
        return clienteRepository.save(Cliente.builder().nome("Cliente Csrf").email(email)
                .telefone("98999990000").cpf(cpf).senha(passwordEncoder.encode(SENHA)).build());
    }

    /** Abre a página nesta sessão e devolve o token do formulário dela. */
    private String tokenDaPagina(String caminho) throws Exception {
        return TokenCsrfDaPagina.de(mockMvc.perform(get(caminho).session(sessao))
                .andExpect(status().isOk()).andReturn());
    }

    private ResultActions enviar(MockHttpServletRequestBuilder formulario, String token) throws Exception {
        return mockMvc.perform(formulario.session(sessao).param("_csrf", token));
    }

    private ResultActions login(String token, String email, String senha) throws Exception {
        return enviar(post("/portal/login").param("email", email).param("senha", senha), token);
    }

    private ResultActions logout(String token) throws Exception {
        return enviar(post("/portal/logout"), token);
    }

    private Object clienteLogado() {
        return sessao.getAttribute("clienteLogado");
    }

    /**
     * Já logado: o token de antes da entrada é recusado (o cliente continua logado, o POST não
     * passou) e o de uma página carregada depois é aceito.
     */
    private void tokenAntigoRecusadoENovoAceito(String tokenAntigo) throws Exception {
        logout(tokenAntigo).andExpect(redirectedUrl(SESSAO_EXPIRADA));
        assertThat(clienteLogado()).as("o envio com o token antigo não saiu da conta").isNotNull();

        logout(tokenDaPagina("/portal")).andExpect(redirectedUrl("/portal"));
        assertThat(clienteLogado()).as("o envio com o token novo saiu da conta").isNull();
    }

    @Test
    @DisplayName("login: o formulário aberto antes de entrar é recusado depois; a página carregada depois funciona")
    void login() throws Exception {
        clienteComSenha("csrf.login@teste.com", "71000000001");
        String antes = tokenDaPagina("/portal");

        login(antes, "csrf.login@teste.com", SENHA).andExpect(redirectedUrl("/portal"))
                .andExpect(flash().attribute("mensagemSucesso", containsString("Bem-vindo")));

        tokenAntigoRecusadoENovoAceito(antes);
    }

    @Test
    @DisplayName("cadastro com entrada automática: o token de antes do cadastro é recusado depois; o novo é aceito")
    void cadastro() throws Exception {
        String antes = tokenDaPagina("/portal/cadastro");

        enviar(post("/portal/cadastro").with(cadastroAberto()).param("nome", "Pessoa Csrf Cadastro").param("email", "csrf.cadastro@teste.com")
                .param("telefone", "98999991111").param("cpf", "71000000002")
                .param("senha", SENHA).param("confirmarSenha", SENHA), antes)
                .andExpect(redirectedUrl("/portal"))
                .andExpect(flash().attribute("mensagemSucesso", containsString("Cadastro realizado")));
        assertThat(clienteLogado()).isNotNull();

        tokenAntigoRecusadoENovoAceito(antes);
    }

    @Test
    @DisplayName("ativação: o token da página do link é recusado depois de entrar; o novo é aceito")
    void ativacao() throws Exception {
        Cliente semSenha = clienteRepository.save(Cliente.builder().nome("Pessoa Csrf Ativacao")
                .email("csrf.ativacao@teste.com").telefone("98999992222").cpf("71000000003").build());
        String codigo = ativacaoPortalService.gerarLink(semSenha.getId()).codigo();
        String antes = tokenDaPagina("/portal/ativar?token=" + codigo);

        enviar(post("/portal/ativar").param("token", codigo).param("senha", SENHA).param("confirmarSenha", SENHA), antes)
                .andExpect(redirectedUrl("/portal"))
                .andExpect(flash().attribute("mensagemSucesso", containsString("Senha criada")));
        assertThat(clienteLogado()).isNotNull();

        tokenAntigoRecusadoENovoAceito(antes);
    }

    @Test
    @DisplayName("logout: o formulário aberto antes de sair é recusado depois; a página carregada depois funciona")
    void logout() throws Exception {
        clienteComSenha("csrf.logout@teste.com", "71000000004");
        login(tokenDaPagina("/portal"), "csrf.logout@teste.com", SENHA).andExpect(redirectedUrl("/portal"));
        String antes = tokenDaPagina("/portal"); // home do cliente, com o botão Sair

        logout(antes).andExpect(redirectedUrl("/portal"));
        assertThat(clienteLogado()).isNull();

        // O token de antes de sair não serve para entrar de novo
        login(antes, "csrf.logout@teste.com", SENHA).andExpect(redirectedUrl(SESSAO_EXPIRADA));
        assertThat(clienteLogado()).as("o envio com o token antigo não entrou").isNull();

        login(tokenDaPagina("/portal"), "csrf.logout@teste.com", SENHA).andExpect(redirectedUrl("/portal"))
                .andExpect(flash().attribute("mensagemSucesso", containsString("Bem-vindo")));
        assertThat(clienteLogado()).isNotNull();
    }

    @Test
    @DisplayName("senha errada não troca o token: a página seguinte ainda envia e entra")
    void loginRecusadoNaoPrende() throws Exception {
        clienteComSenha("csrf.errada@teste.com", "71000000005");

        login(tokenDaPagina("/portal"), "csrf.errada@teste.com", "errada")
                .andExpect(redirectedUrl("/portal"))
                .andExpect(flash().attribute("mensagemErro", "E-mail ou senha inválidos."));
        assertThat(clienteLogado()).isNull();

        login(tokenDaPagina("/portal"), "csrf.errada@teste.com", SENHA).andExpect(redirectedUrl("/portal"))
                .andExpect(flash().attribute("mensagemSucesso", containsString("Bem-vindo")));
        assertThat(clienteLogado()).isNotNull();
    }

    @Test
    @DisplayName("painel sem mudança: o formLogin já troca o token; o de antes é recusado e o novo é aceito")
    void painelContinuaTrocandoNoFormLogin() throws Exception {
        String antes = tokenDaPagina("/web/login");

        enviar(post("/web/login").param("username", "admin").param("password", "admin123"), antes)
                .andExpect(redirectedUrl("/dashboard"));

        enviar(post("/web/logout"), antes).andExpect(redirectedUrl("/web/login?expirada"));
        enviar(post("/web/logout"), tokenDaPagina("/dashboard")).andExpect(redirectedUrl("/web/login?logout"));
    }

    /**
     * Efeito aceito: painel e portal dividem a sessão e, nela, um token só. Trocar o token no portal
     * também invalida uma página do painel aberta antes em outra aba; o admin continua logado e uma
     * página do painel carregada depois envia normalmente.
     */
    @Test
    @DisplayName("efeito aceito: login no portal invalida a página do painel aberta antes; a carregada depois funciona")
    void portalInvalidaPaginaDoPainelAbertaAntes() throws Exception {
        enviar(post("/web/login").param("username", "admin").param("password", "admin123"), tokenDaPagina("/web/login"))
                .andExpect(redirectedUrl("/dashboard"));
        String paginaDoPainel = tokenDaPagina("/dashboard"); // aba do painel aberta

        clienteComSenha("csrf.abas@teste.com", "71000000006");
        login(tokenDaPagina("/portal"), "csrf.abas@teste.com", SENHA).andExpect(redirectedUrl("/portal"));

        enviar(post("/web/logout"), paginaDoPainel).andExpect(redirectedUrl("/web/login?expirada"));
        mockMvc.perform(get("/dashboard").session(sessao))
                .andExpect(status().isOk()); // o envio recusado não tirou o admin do painel

        enviar(post("/web/logout"), tokenDaPagina("/dashboard")).andExpect(redirectedUrl("/web/login?logout"));
    }
}
