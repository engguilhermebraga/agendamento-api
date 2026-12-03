package com.guilhermebraga.agendamento_api.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * O CORS de {@code app.cors.allowed-origins} vale só para a API (T11). Painel e portal são páginas
 * e formulários do próprio site: não respondem com {@code Access-Control-Allow-Origin} nem
 * {@code Access-Control-Allow-Credentials}, nem para uma origem listada.
 * <p>
 * Antes, a cadeia web herdava o CORS da API: um site listado conseguia ler, pelo navegador, páginas
 * do painel com o cookie do admin. As origens são as mesmas do {@link CorsDaApiIntegrationTest}.
 */
@SpringBootTest(properties = "app.cors.allowed-origins=http://localhost:3000, https://app.exemplo.com.br")
@DisplayName("Segurança — CORS só na API, fora do painel e do portal")
class CorsSoNaApiIntegrationTest {

    private static final String ORIGEM_LISTADA = "https://app.exemplo.com.br";

    @Autowired
    private WebApplicationContext context;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private static void semCors(ResultActions resposta) throws Exception {
        resposta.andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS));
    }

    @ParameterizedTest(name = "GET {0}")
    @ValueSource(strings = {"/web/login", "/portal", "/portal/cadastro", "/api-docs"})
    @DisplayName("páginas do painel e do portal (e o OpenAPI) abrem sem cabeçalho de CORS, mesmo para uma origem listada")
    void paginasSemCors(String caminho) throws Exception {
        semCors(mockMvc.perform(get(caminho).header(HttpHeaders.ORIGIN, ORIGEM_LISTADA))
                .andExpect(status().isOk()));
    }

    private ResultActions preflight(String caminho, RequestPostProcessor... extras) throws Exception {
        MockHttpServletRequestBuilder requisicao = options(caminho)
                .header(HttpHeaders.ORIGIN, ORIGEM_LISTADA)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST");
        for (RequestPostProcessor extra : extras) {
            requisicao = requisicao.with(extra);
        }
        return mockMvc.perform(requisicao);
    }

    @ParameterizedTest(name = "OPTIONS {0}")
    @ValueSource(strings = {"/web/clientes", "/dashboard"})
    @DisplayName("preflight de uma origem listada para o painel, sem login: vai para o login, sem cabeçalho de CORS")
    void preflightDoPainelSemLogin(String caminho) throws Exception {
        semCors(preflight(caminho).andExpect(redirectedUrl("/web/login")));
    }

    @ParameterizedTest(name = "OPTIONS {0}")
    @ValueSource(strings = {"/web/clientes", "/dashboard"})
    @DisplayName("preflight de uma origem listada para o painel, com o admin logado: respondido sem cabeçalho de CORS")
    void preflightDoPainelComAdmin(String caminho) throws Exception {
        semCors(preflight(caminho, user("admin").roles("ADMIN")).andExpect(status().isOk()));
    }

    @Test
    @DisplayName("preflight de uma origem listada para a ativação do portal: respondido sem cabeçalho de CORS")
    void preflightDoPortal() throws Exception {
        semCors(preflight("/portal/ativar").andExpect(status().isOk()));
    }

    @Test
    @DisplayName("tela do painel lida pelo admin logado, com Origin de uma origem listada: sem cabeçalho de CORS")
    void painelComAdminSemCors() throws Exception {
        semCors(mockMvc.perform(get("/web/clientes").with(user("admin").roles("ADMIN"))
                        .header(HttpHeaders.ORIGIN, ORIGEM_LISTADA))
                .andExpect(status().isOk()));
    }

    @Test
    @DisplayName("POST de outro site para o portal: sem cabeçalho de CORS e recusado pelo CSRF")
    void postDeOutroSiteNoPortal() throws Exception {
        // Falha de CSRF no portal volta para a identificação com aviso (SecurityConfig.tratarAcessoNegado)
        semCors(mockMvc.perform(post("/portal/login").header(HttpHeaders.ORIGIN, ORIGEM_LISTADA)
                        .param("email", "alguem@teste.com").param("senha", "qualquer"))
                .andExpect(redirectedUrl("/portal?sessaoExpirada")));
    }

    @Test
    @DisplayName("a mesma origem continua liberada na API (preflight com Access-Control-Allow-Origin e credenciais)")
    void apiContinuaComCors() throws Exception {
        mockMvc.perform(options("/api/v1/servicos")
                        .header(HttpHeaders.ORIGIN, ORIGEM_LISTADA)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ORIGEM_LISTADA))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));
    }
}
