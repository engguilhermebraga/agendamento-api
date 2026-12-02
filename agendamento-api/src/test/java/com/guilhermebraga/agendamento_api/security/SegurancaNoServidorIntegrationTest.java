package com.guilhermebraga.agendamento_api.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;

import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Cookie de sessão, redirecionamentos e caminhos de {@code /webjars/**} com o servidor de verdade
 * (Tomcat em porta aleatória). O MockMvc não monta o {@code Set-Cookie} nem o {@code Location} como o
 * Tomcat e não normaliza o caminho antes da segurança, então estes casos só valem aqui.
 * <p>
 * O {@code application.properties} dos testes substitui o principal: o {@code SameSite} conferido
 * aqui vem do código ({@code CookieDeSessaoConfig}), o mesmo que vale em produção.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("Segurança no servidor real — cookie SameSite=Lax, redirecionamentos relativos e /webjars sem atalho para o painel")
class SegurancaNoServidorIntegrationTest {

    private static final Pattern CAMPO_CSRF = Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"");

    @Value("${local.server.port}")
    private int porta;

    private HttpClient cliente;

    @BeforeEach
    void setUp() {
        cliente = HttpClient.newBuilder()
                .cookieHandler(new CookieManager())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    private HttpResponse<String> get(String caminho) throws Exception {
        return cliente.send(HttpRequest.newBuilder(URI.create("http://localhost:" + porta + caminho)).GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static String cookieDeSessao(HttpResponse<?> resposta) {
        List<String> cookies = resposta.headers().allValues(HttpHeaders.SET_COOKIE);
        return cookies.stream().filter(c -> c.startsWith("JSESSIONID=")).findFirst()
                .orElseThrow(() -> new AssertionError("sem JSESSIONID no Set-Cookie: " + cookies));
    }

    @Nested
    @DisplayName("Cookie de sessão (JSESSIONID)")
    class CookieDeSessao {

        @Test
        @DisplayName("GET /web/login cria a sessão com SameSite=Lax e HttpOnly")
        void telaDeLogin() throws Exception {
            HttpResponse<String> resposta = get("/web/login");

            assertThat(resposta.statusCode()).isEqualTo(200);
            assertThat(cookieDeSessao(resposta)).contains("; SameSite=Lax").contains("; HttpOnly");
        }

        @Test
        @DisplayName("a sessão nova do login do painel (id trocado) também sai com SameSite=Lax e HttpOnly")
        void sessaoNovaDoLogin() throws Exception {
            HttpResponse<String> tela = get("/web/login");
            Matcher csrf = CAMPO_CSRF.matcher(tela.body());
            assertThat(csrf.find()).as("campo _csrf na tela de login").isTrue();

            HttpResponse<String> login = cliente.send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + porta + "/web/login"))
                            .header(HttpHeaders.CONTENT_TYPE, "application/x-www-form-urlencoded")
                            .POST(HttpRequest.BodyPublishers.ofString("username=admin&password=admin123&_csrf="
                                    + URLEncoder.encode(csrf.group(1), StandardCharsets.UTF_8)))
                            .build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

            assertThat(login.statusCode()).isEqualTo(302);
            assertThat(cookieDeSessao(login)).contains("; SameSite=Lax").contains("; HttpOnly");
            // Relativo: atrás de um proxy com HTTPS, um http:// absoluto seria recusado pela CSP (form-action 'self')
            assertThat(login.headers().firstValue(HttpHeaders.LOCATION)).hasValue("/dashboard");
        }
    }

    @Nested
    @DisplayName("Redirecionamentos relativos (CSP form-action 'self' atrás de proxy)")
    class Redirecionamentos {

        @Test
        @DisplayName("sem login, o painel redireciona com Location relativo, sem http:// nem domínio")
        void painelSemLogin() throws Exception {
            HttpResponse<String> resposta = get("/dashboard");

            assertThat(resposta.statusCode()).isEqualTo(302);
            assertThat(resposta.headers().firstValue(HttpHeaders.LOCATION)).hasValue("/web/login");
        }

        @Test
        @DisplayName("POST do portal (sair) redireciona com Location relativo")
        void postDoPortal() throws Exception {
            HttpResponse<String> portal = get("/portal");
            Matcher csrf = CAMPO_CSRF.matcher(portal.body());
            assertThat(csrf.find()).as("campo _csrf no portal").isTrue();

            HttpResponse<String> sair = cliente.send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + porta + "/portal/logout"))
                            .header(HttpHeaders.CONTENT_TYPE, "application/x-www-form-urlencoded")
                            .POST(HttpRequest.BodyPublishers.ofString(
                                    "_csrf=" + URLEncoder.encode(csrf.group(1), StandardCharsets.UTF_8)))
                            .build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

            assertThat(sair.statusCode()).isEqualTo(302);
            assertThat(sair.headers().firstValue(HttpHeaders.LOCATION)).hasValueSatisfying(
                    destino -> assertThat(destino).startsWith("/portal").doesNotContain("://"));
        }
    }

    @Nested
    @DisplayName("/webjars/** é público só para os arquivos")
    class WebJars {

        @Test
        @DisplayName("o CSS do Bootstrap abre sem login")
        void arquivoAbre() throws Exception {
            HttpResponse<String> resposta = get("/webjars/bootstrap/dist/css/bootstrap.min.css");

            assertThat(resposta.statusCode()).isEqualTo(200);
            assertThat(resposta.headers().firstValue(HttpHeaders.CONTENT_TYPE)).hasValueSatisfying(
                    tipo -> assertThat(tipo).startsWith("text/css"));
        }

        @ParameterizedTest
        @ValueSource(strings = {"/webjars/..;/dashboard", "/webjars/%2e%2e/dashboard",
                "/webjars/%2E%2E/web/clientes", "/webjars/..%2fdashboard", "/webjars/;x/../dashboard"})
        @DisplayName("caminho que tenta sair de /webjars para o painel é recusado")
        void naoAbreOPainel(String caminho) throws Exception {
            HttpResponse<String> resposta = get(caminho);

            assertThat(resposta.statusCode()).as(caminho).isEqualTo(400);
            assertThat(resposta.body()).as(caminho).doesNotContain("Dashboard").doesNotContain("Clientes");
        }
    }
}
