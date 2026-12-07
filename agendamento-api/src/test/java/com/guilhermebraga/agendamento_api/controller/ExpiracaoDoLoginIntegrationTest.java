package com.guilhermebraga.agendamento_api.controller;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Base64;
import java.util.TimeZone;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code expiracao} do {@code POST /api/v1/auth/login}: instante exato em UTC (ISO-8601 com {@code Z}),
 * igual ao claim {@code exp} do token e independente do fuso da JVM.
 * Perfil test: admin/admin123.
 */
@SpringBootTest
@DisplayName("Integração — expiracao do login da API em UTC")
class ExpiracaoDoLoginIntegrationTest {

    /** ISO-8601 em UTC com precisão de segundos, como o {@code exp} do JWT: 2026-12-02T22:05:40Z. */
    private static final String ISO_UTC_EM_SEGUNDOS = "^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z$";

    @Autowired
    private WebApplicationContext context;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    /** Faz o login e devolve o corpo da resposta, conferindo que {@code expiracao} é texto. */
    private String login() throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin\",\"senha\":\"admin123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tipo").value("Bearer"))
                .andExpect(jsonPath("$.expiracao").isString())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    /** Lê o claim {@code exp} (segundos desde a época) direto do payload do token, sem a biblioteca de JWT. */
    private static Instant claimExp(String token) {
        String payload = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
        Number exp = JsonPath.read(payload, "$.exp");
        return Instant.ofEpochSecond(exp.longValue());
    }

    /** Confere formato e valor: texto ISO-8601 UTC igual ao {@code exp} do token. */
    private static void confereExpiracaoEmUtc(String corpo) {
        String expiracao = JsonPath.read(corpo, "$.expiracao");
        String token = JsonPath.read(corpo, "$.token");

        assertThat(expiracao).matches(ISO_UTC_EM_SEGUNDOS);
        assertThat(Instant.parse(expiracao)).isEqualTo(claimExp(token));
        assertThat(expiracao).isEqualTo(claimExp(token).toString());
    }

    @Test
    @DisplayName("expiracao é texto ISO-8601 terminado em Z, nunca número")
    void expiracaoEmTextoIsoUtc() throws Exception {
        String expiracao = JsonPath.read(login(), "$.expiracao");

        assertThat(expiracao).endsWith("Z").matches(ISO_UTC_EM_SEGUNDOS);
    }

    @Test
    @DisplayName("expiracao é o mesmo instante do claim exp do token (precisão de segundos)")
    void expiracaoIgualAoClaimExp() throws Exception {
        confereExpiracaoEmUtc(login());
    }

    @Test
    @DisplayName("sem jwt.expiration-ms configurado, o token do login vale 1 h (padrão do JwtTokenProvider)")
    void tokenValeUmaHoraPorPadrao() throws Exception {
        // O exp é gravado em segundos (truncado), então a janela começa 1 s antes
        Instant antes = Instant.now();
        Instant expiracao = Instant.parse(JsonPath.read(login(), "$.expiracao"));
        Instant depois = Instant.now();

        assertThat(expiracao).isBetween(
                antes.plus(Duration.ofHours(1)).minusSeconds(1),
                depois.plus(Duration.ofHours(1)));
    }

    @Test
    @DisplayName("com a JVM em America/Sao_Paulo, expiracao continua em UTC e igual ao exp")
    void expiracaoNaoDependeDoFusoDaJvm() throws Exception {
        TimeZone fusoOriginal = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Sao_Paulo"));
            assertThat(ZoneId.systemDefault()).isEqualTo(ZoneId.of("America/Sao_Paulo"));

            confereExpiracaoEmUtc(login());
        } finally {
            TimeZone.setDefault(fusoOriginal);
        }
        assertThat(TimeZone.getDefault()).isEqualTo(fusoOriginal);
    }
}
