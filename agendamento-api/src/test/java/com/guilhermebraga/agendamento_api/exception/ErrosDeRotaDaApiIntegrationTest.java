package com.guilhermebraga.agendamento_api.exception;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 404 de rota inexistente e 405 de método não mapeado em {@code /api/**} no JSON de erro da API
 * ({@link ErrosDeRotaDaApi}), com a segurança decidindo antes do roteamento.
 * Perfil test: admin/admin123 e user/user123.
 * As páginas de erro HTML do painel e do portal ficam em {@code ErrosDeRotaNoServidorIntegrationTest}.
 */
@SpringBootTest
@DisplayName("ErrosDeRotaDaApi — 404 e 405 da API no JSON de erro")
class ErrosDeRotaDaApiIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private static String corpo(MvcResult res) {
        return new String(res.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }

    private String token(String usuario, String senha) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + usuario + "\",\"senha\":\"" + senha + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return "Bearer " + res.getResponse().getContentAsString()
                .replaceAll(".*\"token\"\\s*:\\s*\"([^\"]+)\".*", "$1");
    }

    /** JSON do {@link CorpoDeErro}: exatamente os quatro campos, com status, erro e mensagem esperados. */
    private ResultMatcher erroJson(int status, String erro, String mensagem) {
        List<ResultMatcher> verificacoes = List.of(
                content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON),
                jsonPath("$.timestamp").isNotEmpty(),
                jsonPath("$.status").value(status),
                jsonPath("$.erro").value(erro),
                jsonPath("$.mensagem").value(mensagem));
        return resultado -> {
            for (ResultMatcher verificacao : verificacoes) {
                verificacao.match(resultado);
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> json = jsonMapper.readValue(corpo(resultado), Map.class);
            assertThat(json.keySet()).containsExactly("timestamp", "status", "erro", "mensagem");
        };
    }

    /** Sem caminho pedido, stack trace, nome de classe ou mensagem interna da exceção. */
    private static void assertSemDetalhesInternos(MvcResult res, String caminhoPedido) {
        assertThat(corpo(res))
                .doesNotContain(caminhoPedido)
                .doesNotContain("\"path\"")
                .doesNotContainIgnoringCase("exception")
                .doesNotContainIgnoringCase("trace")
                .doesNotContain("org.springframework")
                .doesNotContain("No static resource")
                .doesNotContain("not supported");
    }

    @Test
    @DisplayName("Rota inexistente com token válido → 404 no JSON da API, sem repetir o caminho")
    void rotaInexistenteComToken404() throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/rota-inexistente")
                        .header(HttpHeaders.AUTHORIZATION, token("user", "user123")))
                .andExpect(status().isNotFound())
                .andExpect(erroJson(404, "Not Found", CorpoDeErro.MENSAGEM_NAO_ENCONTRADO))
                .andReturn();

        assertSemDetalhesInternos(res, "rota-inexistente");
    }

    @Test
    @DisplayName("Rota inexistente com o caminho codificado (/%61pi = /api) → o mesmo 404 no JSON da API")
    void rotaInexistenteComCaminhoCodificado404() throws Exception {
        // A segurança e o Spring MVC comparam o caminho decodificado: /%61pi/... é /api/...
        MvcResult res = mockMvc.perform(get(URI.create("/%61pi/v1/rota-inexistente"))
                        .header(HttpHeaders.AUTHORIZATION, token("user", "user123")))
                .andExpect(status().isNotFound())
                .andExpect(erroJson(404, "Not Found", CorpoDeErro.MENSAGEM_NAO_ENCONTRADO))
                .andReturn();

        assertSemDetalhesInternos(res, "rota-inexistente");
    }

    @Test
    @DisplayName("Rota inexistente na parte pública da API (/auth) sem token → 404 no JSON da API")
    void rotaPublicaInexistenteSemToken404() throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/auth/inexistente"))
                .andExpect(status().isNotFound())
                .andExpect(erroJson(404, "Not Found", CorpoDeErro.MENSAGEM_NAO_ENCONTRADO))
                .andReturn();

        assertSemDetalhesInternos(res, "inexistente");
    }

    @Test
    @DisplayName("Método não mapeado (GET em /auth/login, só POST) → 405 no JSON da API com Allow: POST")
    void metodoNaoMapeado405ComAllow() throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/auth/login"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string(HttpHeaders.ALLOW, "POST"))
                .andExpect(erroJson(405, "Method Not Allowed", CorpoDeErro.MENSAGEM_METODO_NAO_PERMITIDO))
                .andReturn();

        assertSemDetalhesInternos(res, "/auth/login");
    }

    @Test
    @DisplayName("Método não mapeado numa rota protegida com token ADMIN → 405 com os métodos aceitos no Allow")
    void metodoNaoMapeadoComToken405() throws Exception {
        MvcResult res = mockMvc.perform(patch("/api/v1/servicos")
                        .header(HttpHeaders.AUTHORIZATION, token("admin", "admin123")))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string(HttpHeaders.ALLOW, containsString("GET")))
                .andExpect(header().string(HttpHeaders.ALLOW, containsString("POST")))
                .andExpect(header().string(HttpHeaders.ALLOW, not(containsString("PATCH"))))
                .andExpect(erroJson(405, "Method Not Allowed", CorpoDeErro.MENSAGEM_METODO_NAO_PERMITIDO))
                .andReturn();

        assertSemDetalhesInternos(res, "/servicos");
    }

    @Test
    @DisplayName("Rota inexistente sem token → 401 (a segurança decide antes; não revela se a rota existe)")
    void rotaInexistenteSemToken401() throws Exception {
        for (String caminho : List.of("/api/v1/rota-inexistente", "/api/fora-da-v1")) {
            mockMvc.perform(get(caminho))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                    .andExpect(erroJson(401, "Unauthorized", CorpoDeErro.MENSAGEM_NAO_AUTENTICADO));
        }
        // Método não mapeado numa rota existente também não passa da segurança
        mockMvc.perform(patch("/api/v1/servicos"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist(HttpHeaders.ALLOW));
    }

    @Test
    @DisplayName("Rota inexistente com token USER num método de escrita → 403 (a segurança decide antes)")
    void rotaInexistenteComUserEmEscrita403() throws Exception {
        String tokenUser = token("user", "user123");

        mockMvc.perform(post("/api/v1/rota-inexistente").header(HttpHeaders.AUTHORIZATION, tokenUser))
                .andExpect(status().isForbidden())
                .andExpect(erroJson(403, "Forbidden", CorpoDeErro.MENSAGEM_ACESSO_NEGADO));
        mockMvc.perform(delete("/api/v1/rota-inexistente/1").header(HttpHeaders.AUTHORIZATION, tokenUser))
                .andExpect(status().isForbidden())
                .andExpect(erroJson(403, "Forbidden", CorpoDeErro.MENSAGEM_ACESSO_NEGADO));
    }

    @Test
    @DisplayName("404 lançado por um controller continua no GlobalExceptionHandler, com a mensagem própria")
    void naoFoiEncontradoPeloControllerMantemMensagem() throws Exception {
        mockMvc.perform(get("/api/v1/servicos/999999")
                        .header(HttpHeaders.AUTHORIZATION, token("admin", "admin123")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.mensagem").value(containsString("999999")));
    }

    @Test
    @DisplayName("Swagger UI e /api-docs continuam funcionando (fora de /api/**)")
    void swaggerContinuaFuncionando() throws Exception {
        mockMvc.perform(get("/api-docs"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.openapi").exists());
        mockMvc.perform(get("/swagger-ui.html"))
                .andExpect(status().is3xxRedirection());
    }
}
