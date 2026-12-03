package com.guilhermebraga.agendamento_api.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Content-Security-Policy das duas cadeias do {@code SecurityConfig} e o Bootstrap servido pelo app
 * ({@code /webjars/**}). As políticas são conferidas pelo texto exato, escrito aqui de novo (e não
 * lido das constantes), para que uma mudança no {@code SecurityConfig} quebre o teste.
 * <p>
 * O MockMvc só confere o cabeçalho: quem aplica a política é o navegador. O que impede uma tela de
 * quebrar com ela é o {@link TemplatesCompativeisComCspTest}.
 */
@SpringBootTest
@DisplayName("CSP — Content-Security-Policy no painel, no portal, no Swagger e na API; WebJars sem login")
class PoliticaDeConteudoIntegrationTest {

    static final String CSP_DA_WEB = "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; "
            + "img-src 'self' data:; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'self'";
    static final String CSP_DA_API = "default-src 'none'; frame-ancestors 'none'";
    private static final String CSP = "Content-Security-Policy";

    @Autowired
    private WebApplicationContext context;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private static ResultMatcher cspDaWeb() {
        return resultado -> {
            header().string(CSP, CSP_DA_WEB).match(resultado);
            header().string("X-Frame-Options", "SAMEORIGIN").match(resultado);
        };
    }

    private static ResultMatcher cspDaApi() {
        return header().string(CSP, CSP_DA_API);
    }

    private static String corpo(MvcResult res) {
        return new String(res.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }

    /**
     * Versão do WebJar no classpath (a do {@code pom.xml}), lida do {@code pom.properties} dele.
     * O teste confere o arquivo servido contra ela, e não contra um número fixo: assim um PR do
     * Dependabot que atualize o Bootstrap não quebra o teste, e um arquivo de outra versão ainda falha.
     */
    private static String versaoDoWebJar(String artefato) throws IOException {
        String caminho = "META-INF/maven/org.webjars.npm/" + artefato + "/pom.properties";
        try (InputStream entrada = PoliticaDeConteudoIntegrationTest.class.getClassLoader().getResourceAsStream(caminho)) {
            assertThat(entrada).as(caminho).isNotNull();
            Properties propriedades = new Properties();
            propriedades.load(entrada);
            return propriedades.getProperty("version");
        }
    }

    @Nested
    @DisplayName("WebJars e app.js: servidos pelo app, sem login")
    class ArquivosDoApp {

        @Test
        @DisplayName("CSS e JS do Bootstrap por caminho sem versão → 200 sem login, na versão do WebJar do pom")
        void bootstrap() throws Exception {
            MvcResult css = mockMvc.perform(get("/webjars/bootstrap/dist/css/bootstrap.min.css"))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith("text/css"))
                    .andExpect(cspDaWeb())
                    .andReturn();
            String versao = versaoDoWebJar("bootstrap");
            assertThat(versao).as("linha do Bootstrap usada pelos templates").startsWith("5.");
            assertThat(corpo(css)).as("versão do WebJar").contains("Bootstrap  v" + versao);

            MvcResult js = mockMvc.perform(get("/webjars/bootstrap/dist/js/bootstrap.bundle.min.js"))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith("text/javascript"))
                    .andReturn();
            assertThat(corpo(js)).contains("Bootstrap v" + versao);
        }

        @Test
        @DisplayName("CSS e fonte woff2 do Bootstrap Icons → 200 sem login, na versão do WebJar do pom")
        void bootstrapIcons() throws Exception {
            MvcResult css = mockMvc.perform(get("/webjars/bootstrap-icons/font/bootstrap-icons.min.css"))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith("text/css"))
                    .andReturn();
            assertThat(corpo(css)).contains("Bootstrap Icons v" + versaoDoWebJar("bootstrap-icons"))
                    .as("a fonte é relativa ao CSS, também em /webjars").contains("fonts/bootstrap-icons.woff2");

            mockMvc.perform(get("/webjars/bootstrap-icons/font/fonts/bootstrap-icons.woff2"))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith("font/woff2"));
        }

        @Test
        @DisplayName("static/js/app.js → 200 sem login, como JavaScript")
        void appJs() throws Exception {
            mockMvc.perform(get("/js/app.js"))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith("text/javascript"))
                    .andExpect(cspDaWeb());
        }

        @Test
        @DisplayName("/webjars/..;/dashboard: a regra pública não abre o painel (pedido recusado)")
        void caminhoComPontoEVirgulaNaoAbreOPainel() throws Exception {
            MvcResult res = mockMvc.perform(get(URI.create("/webjars/..;/dashboard")))
                    .andExpect(status().isBadRequest())
                    .andReturn();
            assertThat(corpo(res)).doesNotContain("Dashboard");
        }

        @Test
        @DisplayName("/webjars/%2e%2e/dashboard (.. codificado): recusado, não abre o painel")
        void caminhoComPontoCodificadoNaoAbreOPainel() throws Exception {
            MvcResult res = mockMvc.perform(get(URI.create("/webjars/%2e%2e/dashboard")))
                    .andExpect(status().isBadRequest())
                    .andReturn();
            assertThat(corpo(res)).doesNotContain("Dashboard");
        }

        @Test
        @DisplayName("controle: sem login, /dashboard continua indo para o login")
        void painelContinuaProtegido() throws Exception {
            mockMvc.perform(get("/dashboard"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/web/login"));
        }
    }

    @Nested
    @DisplayName("Cadeia web: a mesma política em toda resposta")
    class CadeiaWeb {

        @Test
        @DisplayName("login do painel")
        void loginDoPainel() throws Exception {
            mockMvc.perform(get("/web/login")).andExpect(status().isOk()).andExpect(cspDaWeb());
        }

        @Test
        @DisplayName("página do painel com o admin logado")
        void paginaDoPainel() throws Exception {
            mockMvc.perform(get("/web/clientes").with(user("admin").roles("ADMIN")))
                    .andExpect(status().isOk())
                    .andExpect(cspDaWeb());
        }

        @Test
        @DisplayName("redirecionamento do painel sem login")
        void redirecionamentoDoPainel() throws Exception {
            mockMvc.perform(get("/dashboard")).andExpect(status().is3xxRedirection()).andExpect(cspDaWeb());
        }

        @Test
        @DisplayName("portal (identificação e cadastro)")
        void portal() throws Exception {
            mockMvc.perform(get("/portal")).andExpect(status().isOk()).andExpect(cspDaWeb());
            mockMvc.perform(get("/portal/cadastro")).andExpect(status().isOk()).andExpect(cspDaWeb());
        }

        @Test
        @DisplayName("POST do portal (resposta de formulário)")
        void postDoPortal() throws Exception {
            mockMvc.perform(post("/portal/logout").with(csrf()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(cspDaWeb());
        }

        @Test
        @DisplayName("Swagger UI, configuração e /api-docs")
        void swagger() throws Exception {
            mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk()).andExpect(cspDaWeb());
            mockMvc.perform(get("/api-docs/swagger-config")).andExpect(status().isOk()).andExpect(cspDaWeb());
            mockMvc.perform(get("/api-docs")).andExpect(status().isOk()).andExpect(cspDaWeb());
        }

        @Test
        @DisplayName("arquivos estáticos")
        void estaticos() throws Exception {
            mockMvc.perform(get("/css/style.css")).andExpect(status().isOk()).andExpect(cspDaWeb());
        }

        @Test
        @DisplayName("acesso negado (USER no painel → 403)")
        void acessoNegado() throws Exception {
            mockMvc.perform(get("/dashboard").with(user("user").roles("USER")))
                    .andExpect(status().isForbidden())
                    .andExpect(cspDaWeb());
        }

        @Test
        @DisplayName("console H2 desligado (fora do dev): a política vale também em /h2-console/**")
        void consoleH2DesligadoTemCsp() throws Exception {
            mockMvc.perform(get("/h2-console/"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(cspDaWeb());
            mockMvc.perform(get("/h2-console/").with(user("admin").roles("ADMIN")))
                    .andExpect(cspDaWeb());
        }
    }

    @Nested
    @DisplayName("Cadeia da API: JSON não carrega nada")
    class CadeiaDaApi {

        /** Token de verdade, pelo login da API: a cadeia da API só aceita JWT (resposta com a CSP da API). */
        private String token(String usuario, String senha) throws Exception {
            MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"" + usuario + "\",\"senha\":\"" + senha + "\"}"))
                    .andExpect(status().isOk())
                    .andExpect(cspDaApi())
                    .andReturn();
            return corpo(login).replaceAll(".*\"token\"\\s*:\\s*\"([^\"]+)\".*", "$1");
        }

        @Test
        @DisplayName("200 com token")
        void comToken() throws Exception {
            mockMvc.perform(get("/api/v1/servicos").header("Authorization", "Bearer " + token("user", "user123")))
                    .andExpect(status().isOk())
                    .andExpect(cspDaApi());
        }

        @Test
        @DisplayName("401 sem token")
        void semToken() throws Exception {
            mockMvc.perform(get("/api/v1/servicos"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(cspDaApi());
        }

        @Test
        @DisplayName("403 do USER numa escrita")
        void semPapel() throws Exception {
            mockMvc.perform(post("/api/v1/servicos").header("Authorization", "Bearer " + token("user", "user123"))
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden())
                    .andExpect(cspDaApi());
        }
    }
}
