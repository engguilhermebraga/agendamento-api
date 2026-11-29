package com.guilhermebraga.agendamento_api.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Testes das duas cadeias de segurança do {@code SecurityConfig}:
 * API ({@code /api/**}, só JWT, sem CSRF) e web (painel e portal, sessão com CSRF).
 * Perfil test: admin/admin123 e user/user123.
 */
@SpringBootTest
@DisplayName("Segurança — cadeias da API (JWT) e do painel/portal (sessão + CSRF)")
class CadeiasDeSegurancaIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private String token(String usuario, String senha) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + usuario + "\",\"senha\":\"" + senha + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String json = res.getResponse().getContentAsString();
        return json.replaceAll(".*\"token\"\\s*:\\s*\"([^\"]+)\".*", "$1");
    }

    private MockHttpSession loginNoPainel() throws Exception {
        MvcResult res = mockMvc.perform(post("/web/login").with(csrf())
                        .param("username", "admin").param("password", "admin123"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/dashboard"))
                .andReturn();
        return (MockHttpSession) res.getRequest().getSession(false);
    }

    @Nested
    @DisplayName("Painel e portal: CSRF ligado (sem token: redireciona com aviso, sem executar)")
    class Web {

        @Test
        @DisplayName("POST no painel sem token CSRF: não executa e volta ao login com aviso")
        void postNoPainelSemCsrf() throws Exception {
            mockMvc.perform(post("/web/clientes/1/deletar").with(user("admin").roles("ADMIN")))
                    .andExpect(redirectedUrl("/web/login?expirada"));
        }

        @Test
        @DisplayName("POST no painel com token CSRF inválido: não executa")
        void postNoPainelComCsrfInvalido() throws Exception {
            mockMvc.perform(post("/web/clientes/1/deletar").with(user("admin").roles("ADMIN")).with(csrf().useInvalidToken()))
                    .andExpect(redirectedUrl("/web/login?expirada"));
        }

        @Test
        @DisplayName("painel sem o papel ADMIN: continua 403 (não é caso de CSRF)")
        void painelSemPapelAdmin403() throws Exception {
            mockMvc.perform(get("/dashboard").with(user("user").roles("USER")))
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("POST no painel com token CSRF: passa da segurança (redireciona)")
        void postNoPainelComCsrf() throws Exception {
            mockMvc.perform(post("/web/clientes/999/deletar").with(user("admin").roles("ADMIN")).with(csrf()))
                    .andExpect(status().is3xxRedirection());
        }

        @Test
        @DisplayName("POST no portal sem token CSRF: volta ao portal com aviso de sessão expirada")
        void postNoPortalSemCsrf() throws Exception {
            mockMvc.perform(post("/portal/login").param("email", "a@b.com").param("senha", "x"))
                    .andExpect(redirectedUrl("/portal?sessaoExpirada"));
        }

        @Test
        @DisplayName("sair do portal não derruba o login do admin na mesma sessão")
        void logoutDoPortalMantemAdmin() throws Exception {
            MockHttpSession sessao = loginNoPainel();
            sessao.setAttribute("clienteLogado", new Object());
            MvcResult res = mockMvc.perform(post("/portal/logout").session(sessao).with(csrf()))
                    .andExpect(redirectedUrl("/portal"))
                    .andReturn();
            MockHttpSession depois = (MockHttpSession) res.getRequest().getSession(false);
            assertThat(depois).isNotNull();
            assertThat(depois.getAttribute("clienteLogado")).isNull();
            mockMvc.perform(get("/dashboard").session(depois))
                    .andExpect(status().isOk());
        }

        @Test
        @DisplayName("login do painel: sem CSRF → 403; com CSRF → entra no dashboard")
        void loginDoPainel() throws Exception {
            mockMvc.perform(post("/web/login").param("username", "admin").param("password", "admin123"))
                    .andExpect(redirectedUrl("/web/login?expirada"));
            assertThat(loginNoPainel()).isNotNull();
        }

        @Test
        @DisplayName("logout com CSRF: volta para o login")
        void logoutComCsrf() throws Exception {
            mockMvc.perform(post("/web/logout").session(loginNoPainel()).with(csrf()))
                    .andExpect(redirectedUrl("/web/login?logout"));
        }

        @Test
        @DisplayName("portal: cancelar agendamento só por POST com CSRF (GET não cancela)")
        void cancelarNoPortalSoPorPost() throws Exception {
            mockMvc.perform(get("/portal/meus-agendamentos/1/cancelar"))
                    .andExpect(status().isMethodNotAllowed());
            mockMvc.perform(post("/portal/meus-agendamentos/1/cancelar"))
                    .andExpect(redirectedUrl("/portal?sessaoExpirada"));
            // Com CSRF passa da segurança; sem cliente na sessão, o controller volta para o portal
            mockMvc.perform(post("/portal/meus-agendamentos/1/cancelar").with(csrf()))
                    .andExpect(redirectedUrl("/portal"));
        }

        @Test
        @DisplayName("portal: logout só por POST com CSRF")
        void logoutDoPortalSoPorPost() throws Exception {
            mockMvc.perform(get("/portal/logout"))
                    .andExpect(status().isMethodNotAllowed());
            mockMvc.perform(post("/portal/logout"))
                    .andExpect(redirectedUrl("/portal?sessaoExpirada"));
            mockMvc.perform(post("/portal/logout").with(csrf()))
                    .andExpect(redirectedUrl("/portal"));
        }

        @Test
        @DisplayName("painel: logout por GET não encerra a sessão")
        void logoutDoPainelPorGetNaoEncerra() throws Exception {
            MockHttpSession sessao = loginNoPainel();
            mockMvc.perform(get("/web/logout").session(sessao));
            mockMvc.perform(get("/dashboard").session(sessao))
                    .andExpect(status().isOk());
        }

        @Test
        @DisplayName("tela de login traz o campo _csrf escondido")
        void telaDeLoginTemCampoCsrf() throws Exception {
            mockMvc.perform(get("/web/login"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("name=\"_csrf\"")));
        }

        @Test
        @DisplayName("token JWT não autentica o painel (redireciona para o login)")
        void jwtNaoAutenticaPainel() throws Exception {
            mockMvc.perform(get("/dashboard").header("Authorization", "Bearer " + token("admin", "admin123")))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/web/login"));
        }

        @Test
        @DisplayName("console H2 fora do perfil dev: não é público")
        void h2ConsoleNaoPublicoForaDoDev() throws Exception {
            mockMvc.perform(get("/h2-console/"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/web/login"));
        }
    }

    @Nested
    @DisplayName("API: só JWT, sem sessão e sem CSRF")
    class Api {

        @Test
        @DisplayName("sem token: 401 (não redireciona para o login)")
        void semToken401() throws Exception {
            mockMvc.perform(get("/api/v1/servicos"))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("token inválido: 401")
        void tokenInvalido401() throws Exception {
            mockMvc.perform(get("/api/v1/servicos").header("Authorization", "Bearer invalido"))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("login recusado: 401 (não 302)")
        void loginRecusado401() throws Exception {
            mockMvc.perform(post("/api/v1/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"admin\",\"senha\":\"errada\"}"))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("cookie de sessão do painel não autentica a API: 401")
        void sessaoDoPainelNaoAutenticaApi() throws Exception {
            mockMvc.perform(get("/api/v1/servicos").session(loginNoPainel()))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        @Transactional // desfaz o serviço criado: o contexto (e o H2) é compartilhado com outras classes
        @DisplayName("POST com JWT de admin e sem token CSRF: não é barrado pelo CSRF")
        void postComJwtSemCsrf() throws Exception {
            mockMvc.perform(post("/api/v1/servicos")
                            .header("Authorization", "Bearer " + token("admin", "admin123"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"nome\":\"Corte CSRF\",\"duracaoMinutos\":30,\"preco\":50.00}"))
                    .andExpect(status().isCreated());
        }

        @Test
        @DisplayName("JWT de usuário comum: GET 200, POST 403")
        void usuarioComumSoLeitura() throws Exception {
            String token = token("user", "user123");
            mockMvc.perform(get("/api/v1/servicos").header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/servicos")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"nome\":\"X\",\"duracaoMinutos\":30,\"preco\":10.00}"))
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("OpenAPI declara o esquema Bearer JWT (botão Authorize do Swagger UI)")
        void openApiDeclaraBearer() throws Exception {
            mockMvc.perform(get("/api-docs"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("\"bearerAuth\"")))
                    .andExpect(content().string(containsString("\"bearerFormat\":\"JWT\"")));
        }

        @Test
        @DisplayName("API não cria sessão HTTP")
        void apiNaoCriaSessao() throws Exception {
            MvcResult res = mockMvc.perform(get("/api/v1/servicos")
                            .header("Authorization", "Bearer " + token("admin", "admin123")))
                    .andExpect(status().isOk())
                    .andReturn();
            assertThat(res.getRequest().getSession(false)).isNull();
        }
    }
}
