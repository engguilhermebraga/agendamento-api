package com.guilhermebraga.agendamento_api.config;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Documentação da API (springdoc 3.x no Spring Boot 4): Swagger UI e o JSON do OpenAPI abrem sem
 * login, e as propriedades {@code springdoc.*} do {@code application.properties} continuam valendo.
 */
@SpringBootTest
@DisplayName("Documentação da API — Swagger UI e /api-docs com o springdoc 3")
class DocumentacaoDaApiIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private JsonNode openApi() throws Exception {
        MvcResult res = mockMvc.perform(get("/api-docs"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();
        return jsonMapper.readTree(new String(res.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("GET /swagger-ui.html sem login redireciona para o Swagger UI, que responde 200 com HTML")
    void swaggerUiAbreSemLogin() throws Exception {
        MvcResult redirecionamento = mockMvc.perform(get("/swagger-ui.html"))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        String destino = redirecionamento.getResponse().getRedirectedUrl();
        assertThat(destino).as("springdoc.swagger-ui.path leva à página do Swagger UI").isNotBlank()
                .contains("swagger-ui");

        mockMvc.perform(get(destino))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(containsString("swagger-ui")));
    }

    @Test
    @DisplayName("GET /api-docs sem login lista os endpoints de /api/v1/** e o esquema bearerAuth")
    void apiDocsListaEndpointsDaApi() throws Exception {
        JsonNode openApi = openApi();

        assertThat(openApi.path("paths").has("/api/v1/servicos")).isTrue();
        assertThat(openApi.path("paths").has("/api/v1/auth/login")).isTrue();
        assertThat(openApi.path("components").path("securitySchemes").has("bearerAuth")).isTrue();
    }

    @Test
    @DisplayName("Swagger UI ligado continua com seus arquivos em /swagger-ui/**, e a cópia em /webjars/swagger-ui/** fica fechada")
    void copiaDoSwaggerNosWebjarsFechada() throws Exception {
        mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
        mockMvc.perform(get("/swagger-ui/swagger-ui.css")).andExpect(status().isOk());
        // Sem login: vai para o login, em vez de abrir a tela genérica do Swagger
        mockMvc.perform(get("/webjars/swagger-ui/index.html"))
                .andExpect(status().is3xxRedirection())
                .andExpect(result -> assertThat(result.getResponse().getRedirectedUrl()).endsWith("/web/login"));
        // O Bootstrap, nos mesmos WebJars, continua público
        mockMvc.perform(get("/webjars/bootstrap/dist/css/bootstrap.min.css")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("GET /api-docs.yaml sem login devolve o mesmo documento em YAML (antes caía no login)")
    void apiDocsEmYamlAbreSemLogin() throws Exception {
        mockMvc.perform(get("/api-docs.yaml"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("openapi:")))
                .andExpect(content().string(containsString("/api/v1/auth/login")));
    }

    @Test
    @DisplayName("/v3/api-docs (caminho padrão do springdoc, sem uso aqui) não é mais público: sem login vai para o login")
    void caminhoPadraoDoSpringdocNaoEPublico() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().is3xxRedirection())
                .andExpect(result -> assertThat(result.getResponse().getRedirectedUrl()).endsWith("/web/login"));
    }

    @Test
    @DisplayName("springdoc.paths-to-match=/api/v1/**: rotas do painel e do portal ficam fora do /api-docs")
    void soRotasDaApiNoApiDocs() throws Exception {
        List<String> caminhos = new ArrayList<>(openApi().path("paths").propertyNames());

        assertThat(caminhos).isNotEmpty().allMatch(caminho -> caminho.startsWith("/api/v1/"));
        assertThat(caminhos).noneMatch(caminho -> caminho.contains("/portal")
                || caminho.contains("/web") || caminho.contains("/dashboard"));
    }

    @Test
    @DisplayName("sem servidores fixos: o /api-docs traz um único servidor, o endereço da própria requisição")
    void servidorVemDaRequisicao() throws Exception {
        JsonNode openApi = openApi();
        JsonNode servidores = openApi.path("servers");

        assertThat(servidores.size()).isEqualTo(1);
        assertThat(servidores.get(0).path("url").asString()).isEqualTo("http://localhost");
        assertThat(servidores.toString()).doesNotContain("localhost:8081").doesNotContain("api.agendamento.prod.com");
        assertThat(openApi.toString()).doesNotContain("api.agendamento.prod.com");
    }

    @Test
    @DisplayName("contato sem e-mail, com o link do repositório no GitHub")
    void contatoSemEmail() throws Exception {
        JsonNode contato = openApi().path("info").path("contact");

        assertThat(contato.has("email")).isFalse();
        assertThat(contato.path("url").asString()).isEqualTo("https://github.com/engguilhermebraga/agendamento-api");
    }

    @Test
    @DisplayName("springdoc.swagger-ui.operationsSorter=method continua chegando à configuração do Swagger UI")
    void ordenacaoPorMetodoNoSwaggerUi() throws Exception {
        mockMvc.perform(get("/api-docs/swagger-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operationsSorter").value("method"))
                .andExpect(jsonPath("$.url").value("/api-docs"));
    }

    @Test
    @DisplayName("validator-url=none: o Swagger UI não carrega o selo de validator.swagger.io")
    void semSeloDoValidadorOnline() throws Exception {
        mockMvc.perform(get("/api-docs/swagger-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.validatorUrl").value("none"));
    }
}
