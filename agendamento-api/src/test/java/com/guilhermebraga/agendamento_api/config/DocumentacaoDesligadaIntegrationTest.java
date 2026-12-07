package com.guilhermebraga.agendamento_api.config;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Com {@code AGENDAMENTO_DOCUMENTACAO_API=false} (o padrão do prod), o Swagger UI e o documento
 * OpenAPI não existem: as rotas respondem 404 e a API continua funcionando.
 */
@SpringBootTest(properties = "AGENDAMENTO_DOCUMENTACAO_API=false")
@DisplayName("Documentação da API desligada — Swagger UI e /api-docs respondem 404")
class DocumentacaoDesligadaIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @ParameterizedTest(name = "GET {0} → 404")
    @ValueSource(strings = {"/swagger-ui.html", "/swagger-ui/index.html", "/api-docs", "/api-docs.yaml",
            "/api-docs/swagger-config"})
    @DisplayName("rotas da documentação respondem 404, sem login")
    void rotasDaDocumentacaoNaoExistem(String rota) throws Exception {
        mockMvc.perform(get(rota)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("a cópia do Swagger UI nos WebJars também não abre: sem login vai para o login")
    void copiaDoSwaggerNosWebjarsNaoAbre() throws Exception {
        mockMvc.perform(get("/webjars/swagger-ui/index.html"))
                .andExpect(status().is3xxRedirection())
                .andExpect(result -> assertThat(result.getResponse().getRedirectedUrl()).endsWith("/web/login"));
    }

    @Test
    @DisplayName("a API continua funcionando: o login devolve o token")
    void apiContinuaFuncionando() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin\",\"senha\":\"admin123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isString());
    }
}
