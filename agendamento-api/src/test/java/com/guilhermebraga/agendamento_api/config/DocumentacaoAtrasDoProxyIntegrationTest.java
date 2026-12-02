package com.guilhermebraga.agendamento_api.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Swagger atrás de proxy, com o Tomcat de verdade e {@code server.forward-headers-strategy=native}
 * (o que o {@code docker-compose.prod.yml} usa atrás do Caddy): o servidor do {@code /api-docs} é o
 * endereço público com {@code https}, vindo dos cabeçalhos {@code X-Forwarded-*} do proxy.
 * <p>
 * Com servidor real porque quem aplica esses cabeçalhos é o {@code RemoteIpValve} do Tomcat, que o
 * MockMvc não tem.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.forward-headers-strategy=native")
@DisplayName("Documentação da API atrás de proxy — servidor público vindo do X-Forwarded-*")
class DocumentacaoAtrasDoProxyIntegrationTest {

    @Value("${local.server.port}")
    private int porta;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    @DisplayName("requisição do proxy (127.0.0.1) com X-Forwarded-Proto https e X-Forwarded-Host → servidor https público")
    void servidorPublicoAtrasDoProxy() throws Exception {
        HttpRequest requisicao = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta + "/api-docs"))
                .header("X-Forwarded-For", "203.0.113.10")
                .header("X-Forwarded-Proto", "https")
                .header("X-Forwarded-Host", "agendamento.exemplo.com")
                .GET()
                .build();

        HttpResponse<String> resposta;
        try (HttpClient http = HttpClient.newHttpClient()) {
            resposta = http.send(requisicao, HttpResponse.BodyHandlers.ofString());
        }

        assertThat(resposta.statusCode()).isEqualTo(200);
        JsonNode servidores = jsonMapper.readTree(resposta.body()).path("servers");
        assertThat(servidores.size()).isEqualTo(1);
        assertThat(servidores.get(0).path("url").asString()).isEqualTo("https://agendamento.exemplo.com");
    }
}
