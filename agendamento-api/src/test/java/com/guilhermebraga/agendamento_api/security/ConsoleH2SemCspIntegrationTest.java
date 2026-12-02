package com.guilhermebraga.agendamento_api.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Console H2 ligado (perfil {@code dev}, servidor de verdade): {@code /h2-console/**} sai sem a
 * Content-Security-Policy e continua abrindo, porque o console usa script embutido e frames.
 * O resto do app segue com a política. O caso do console desligado está no
 * {@link PoliticaDeConteudoIntegrationTest} (a política vale também nesse caminho).
 * <p>
 * Banco H2 com nome próprio: o perfil dev roda o {@code DataInitializer}, e o banco padrão dos testes
 * é compartilhado entre as classes. Os logs de SQL do dev ficam desligados para não encher o build.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.profiles.active=dev",
        "spring.h2.console.enabled=true",
        "spring.datasource.url=jdbc:h2:mem:console-h2-csp;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "logging.level.org.hibernate.SQL=OFF",
        "logging.level.org.hibernate.orm.jdbc.bind=OFF"
})
@DisplayName("CSP — console H2 do perfil dev fica fora da política e continua abrindo")
class ConsoleH2SemCspIntegrationTest {

    private static final String CSP = "Content-Security-Policy";

    @Value("${local.server.port}")
    private int porta;

    @Autowired
    private Environment environment;

    private HttpClient cliente;

    @BeforeEach
    void setUp() {
        cliente = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
    }

    private HttpResponse<String> get(String caminho) throws Exception {
        return cliente.send(HttpRequest.newBuilder(URI.create("http://localhost:" + porta + caminho)).GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("o contexto está mesmo no perfil dev com o console ligado")
    void perfilDevComConsole() {
        assertThat(environment.acceptsProfiles(Profiles.of("dev"))).isTrue();
        assertThat(environment.getProperty("spring.h2.console.enabled", Boolean.class)).isTrue();
    }

    @Test
    @DisplayName("GET /h2-console/ → 200 com a tela do console, sem Content-Security-Policy")
    void consoleAbreSemCsp() throws Exception {
        HttpResponse<String> resposta = get("/h2-console/");

        assertThat(resposta.statusCode()).isEqualTo(200);
        assertThat(resposta.body()).contains("<title>H2 Console</title>");
        assertThat(resposta.headers().allValues(CSP)).isEmpty();
        assertThat(resposta.headers().firstValue("X-Frame-Options")).as("frames do próprio console")
                .hasValue("SAMEORIGIN");
    }

    @Test
    @DisplayName("arquivos do console (CSS) também saem sem a política")
    void arquivosDoConsoleSemCsp() throws Exception {
        HttpResponse<String> resposta = get("/h2-console/stylesheet.css");

        assertThat(resposta.statusCode()).isEqualTo(200);
        assertThat(resposta.headers().allValues(CSP)).isEmpty();
    }

    @Test
    @DisplayName("no mesmo app dev, fora do console, a política continua (login do painel e portal)")
    void restoDoAppComCsp() throws Exception {
        String politica = "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; "
                + "img-src 'self' data:; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'self'";

        assertThat(get("/web/login").headers().allValues(CSP)).containsExactly(politica);
        assertThat(get("/portal").headers().allValues(CSP)).containsExactly(politica);
    }
}
