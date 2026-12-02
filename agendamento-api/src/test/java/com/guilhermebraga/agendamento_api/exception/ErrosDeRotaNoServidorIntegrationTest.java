package com.guilhermebraga.agendamento_api.exception;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import tools.jackson.databind.json.JsonMapper;

import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 404/405 com o servidor de verdade (Tomcat em porta aleatória), onde o {@code sendError} leva
 * a requisição para a página {@code /error}, coisa que o MockMvc não faz.
 * Prova que a API responde no JSON de erro sem passar pela página de erro e que, fora de
 * {@code /api/**}, o painel e o portal continuam com a página de erro HTML.
 * Confere também a Content-Security-Policy de cada cadeia nas respostas de erro.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("ErrosDeRotaDaApi — 404/405 no servidor real: JSON na API, HTML no painel e no portal")
class ErrosDeRotaNoServidorIntegrationTest {

    private static final Pattern CAMPO_CSRF = Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"");
    private static final String ACCEPT_DO_NAVEGADOR = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8";
    private static final String CSP_DA_WEB = "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; "
            + "img-src 'self' data:; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'self'";
    private static final String CSP_DA_API = "default-src 'none'; frame-ancestors 'none'";

    @Value("${local.server.port}")
    private int porta;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private HttpClient cliente;

    @BeforeEach
    void setUp() {
        cliente = HttpClient.newBuilder()
                .cookieHandler(new CookieManager())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /**
     * GET com o {@code Accept} de um navegador: é ele que faz a página {@code /error} do Spring Boot
     * responder em HTML. Na API, o erro sai em JSON mesmo assim.
     */
    private HttpResponse<String> get(String caminho) throws Exception {
        return cliente.send(HttpRequest.newBuilder(URI.create("http://localhost:" + porta + caminho))
                        .header(HttpHeaders.ACCEPT, ACCEPT_DO_NAVEGADOR)
                        .GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static String tipo(HttpResponse<?> resposta) {
        return resposta.headers().firstValue(HttpHeaders.CONTENT_TYPE).orElse("");
    }

    /** Um único cabeçalho Content-Security-Policy, com a política esperada. */
    private static void assertCsp(HttpResponse<?> resposta, String politica) {
        assertThat(resposta.headers().allValues("Content-Security-Policy")).containsExactly(politica);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> json(HttpResponse<String> resposta) {
        return jsonMapper.readValue(resposta.body(), Map.class);
    }

    @Test
    @DisplayName("API: rota inexistente → 404 no JSON da API, sem os campos da página de erro do Spring")
    void apiRotaInexistente404Json() throws Exception {
        HttpResponse<String> resposta = get("/api/v1/auth/inexistente");

        assertThat(resposta.statusCode()).isEqualTo(404);
        assertThat(tipo(resposta)).startsWith("application/json");
        Map<String, Object> corpo = json(resposta);
        assertThat(corpo.keySet()).containsExactly("timestamp", "status", "erro", "mensagem");
        assertThat(corpo).containsEntry("status", 404).containsEntry("mensagem", CorpoDeErro.MENSAGEM_NAO_ENCONTRADO);
        assertThat(resposta.body()).doesNotContain("inexistente").doesNotContain("\"path\"");
        assertCsp(resposta, CSP_DA_API);
    }

    @Test
    @DisplayName("API: método não mapeado → 405 no JSON da API com Allow")
    void apiMetodoNaoMapeado405Json() throws Exception {
        HttpResponse<String> resposta = get("/api/v1/auth/login");

        assertThat(resposta.statusCode()).isEqualTo(405);
        assertThat(resposta.headers().firstValue(HttpHeaders.ALLOW)).hasValue("POST");
        assertThat(tipo(resposta)).startsWith("application/json");
        Map<String, Object> corpo = json(resposta);
        assertThat(corpo.keySet()).containsExactly("timestamp", "status", "erro", "mensagem");
        assertThat(corpo).containsEntry("status", 405)
                .containsEntry("mensagem", CorpoDeErro.MENSAGEM_METODO_NAO_PERMITIDO);
    }

    @Test
    @DisplayName("Portal: rota inexistente → 404 na página de erro HTML atual")
    void portalRotaInexistente404Html() throws Exception {
        HttpResponse<String> resposta = get("/portal/inexistente");

        assertThat(resposta.statusCode()).isEqualTo(404);
        assertThat(tipo(resposta)).startsWith("text/html");
        assertThat(resposta.body()).contains("Página não encontrada").doesNotContain("\"mensagem\"");
        assertCsp(resposta, CSP_DA_WEB);
    }

    @Test
    @DisplayName("Painel (logado como ADMIN): rota inexistente → 404 na página de erro HTML atual")
    void painelRotaInexistente404Html() throws Exception {
        HttpResponse<String> telaDeLogin = get("/web/login");
        Matcher csrf = CAMPO_CSRF.matcher(telaDeLogin.body());
        assertThat(csrf.find()).as("campo _csrf na tela de login").isTrue();

        String formulario = "username=admin&password=admin123&_csrf="
                + URLEncoder.encode(csrf.group(1), StandardCharsets.UTF_8);
        HttpResponse<String> login = cliente.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + porta + "/web/login"))
                        .header(HttpHeaders.CONTENT_TYPE, "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(formulario))
                        .build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(login.statusCode()).isEqualTo(302);
        assertThat(login.headers().firstValue(HttpHeaders.LOCATION)).hasValueSatisfying(
                destino -> assertThat(destino).endsWith("/dashboard"));

        HttpResponse<String> resposta = get("/web/inexistente");

        assertThat(resposta.statusCode()).isEqualTo(404);
        assertThat(tipo(resposta)).startsWith("text/html");
        assertThat(resposta.body()).contains("Página não encontrada").doesNotContain("\"mensagem\"");
        assertCsp(resposta, CSP_DA_WEB);
    }
}
