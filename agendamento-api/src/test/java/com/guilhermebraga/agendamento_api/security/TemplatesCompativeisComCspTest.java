package com.guilhermebraga.agendamento_api.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guarda da Content-Security-Policy ({@code script-src 'self'}, recursos só do próprio domínio).
 * <p>
 * O MockMvc não aplica a política como o navegador: uma tela com script embutido passaria nos testes
 * de integração e só quebraria no navegador, em silêncio. Este teste lê todos os templates e falha se
 * encontrar o que a política bloqueia:
 * <ul>
 *   <li>{@code <script>} sem {@code src} (código embutido);</li>
 *   <li>atributo de evento ({@code onclick=}, {@code onsubmit=}, {@code th:onclick=}...);</li>
 *   <li>link {@code javascript:};</li>
 *   <li>recurso de outro domínio em {@code <script src>}, {@code <link href>}, {@code <img src>},
 *       {@code <iframe>}, {@code <source>}, {@code <video>}, {@code <embed>} ou {@code <object>} (ex.: CDN);</li>
 *   <li>formulário que envia para outro domínio ({@code form-action 'self'});</li>
 *   <li>{@code url(...)} ou {@code @import} de outro domínio em estilos (ex.: fonte do Google Fonts).</li>
 * </ul>
 * Comentários não contam, exceto os de protótipo do Thymeleaf ({@code <!--/*}{@code /} ... {@code /*}{@code /-->}),
 * cujo conteúdo vira HTML na página.
 * O código das telas vai para {@code static/js/app.js}, ligado por atributos {@code data-*}.
 */
@DisplayName("CSP — templates sem script embutido, eventos, javascript: nem recursos de outro domínio")
class TemplatesCompativeisComCspTest {

    /** Comentário HTML, menos o de protótipo do Thymeleaf ({@code <!--/*}{@code /}), que é renderizado. */
    private static final Pattern COMENTARIO = Pattern.compile("<!--(?!/\\*/).*?-->", Pattern.DOTALL);

    private static final Pattern SCRIPT_EMBUTIDO = Pattern.compile(
            "<script\\b(?![^>]*\\s(?:th:|data-th-)?src\\s*=)[^>]*>", Pattern.CASE_INSENSITIVE);

    private static final Pattern ATRIBUTO_DE_EVENTO = Pattern.compile(
            "\\s(?:th:|data-th-)?on[a-z]+\\s*=\\s*[\"']"
                    + "|th:attr\\s*=\\s*[\"'][^\"']*\\bon[a-z]+\\s*=", Pattern.CASE_INSENSITIVE);

    private static final Pattern LINK_JAVASCRIPT = Pattern.compile("javascript\\s*:", Pattern.CASE_INSENSITIVE);

    private static final String OUTRO_DOMINIO = "\\s*=\\s*[\"']\\s*(?:@\\{\\s*)?(?:https?:)?//";

    private static final Pattern RECURSO_DE_OUTRO_DOMINIO = Pattern.compile(
            "<(?:script|link|img|iframe|source|video|audio|embed|object)\\b[^>]*\\s(?:th:|data-th-)?(?:src|href|data|poster)"
                    + OUTRO_DOMINIO, Pattern.CASE_INSENSITIVE);

    private static final Pattern FORMULARIO_PARA_OUTRO_DOMINIO = Pattern.compile(
            "<form\\b[^>]*\\s(?:th:|data-th-)?action" + OUTRO_DOMINIO, Pattern.CASE_INSENSITIVE);

    private static final Pattern ESTILO_DE_OUTRO_DOMINIO = Pattern.compile(
            "url\\(\\s*[\"']?\\s*(?:https?:)?//|@import\\s+(?:url\\(\\s*)?[\"']?\\s*(?:https?:)?//",
            Pattern.CASE_INSENSITIVE);

    private static final Map<String, Pattern> REGRAS = new LinkedHashMap<>();

    static {
        REGRAS.put("<script> sem src", SCRIPT_EMBUTIDO);
        REGRAS.put("atributo de evento", ATRIBUTO_DE_EVENTO);
        REGRAS.put("link javascript:", LINK_JAVASCRIPT);
        REGRAS.put("recurso de outro domínio", RECURSO_DE_OUTRO_DOMINIO);
        REGRAS.put("formulário para outro domínio", FORMULARIO_PARA_OUTRO_DOMINIO);
        REGRAS.put("estilo de outro domínio", ESTILO_DE_OUTRO_DOMINIO);
    }

    /**
     * Problemas do HTML, um por linha ({@code linha N: regra: trecho}). Comentários não contam
     * (viram só as quebras de linha, para a numeração continuar certa).
     */
    static List<String> problemas(String html) {
        Matcher comentario = COMENTARIO.matcher(html);
        StringBuilder semComentarios = new StringBuilder();
        while (comentario.find()) {
            comentario.appendReplacement(semComentarios, comentario.group().replaceAll("[^\\n]", ""));
        }
        comentario.appendTail(semComentarios);
        String texto = semComentarios.toString();

        List<String> encontrados = new ArrayList<>();
        REGRAS.forEach((nome, regra) -> {
            Matcher m = regra.matcher(texto);
            while (m.find()) {
                int linha = 1 + (int) texto.substring(0, m.start()).chars().filter(c -> c == '\n').count();
                encontrados.add("linha " + linha + ": " + nome + ": " + m.group().strip().replaceAll("\\s+", " "));
            }
        });
        return encontrados;
    }

    private static Map<String, String> templates() throws IOException {
        Map<String, String> porCaminho = new LinkedHashMap<>();
        for (Resource r : new PathMatchingResourcePatternResolver().getResources("classpath*:templates/**/*.html")) {
            String url = r.getURL().toString();
            String caminho = url.substring(url.lastIndexOf("templates/"));
            porCaminho.put(caminho, r.getContentAsString(StandardCharsets.UTF_8));
        }
        return porCaminho;
    }

    @Test
    @DisplayName("nenhum template tem o que a CSP bloqueia")
    void templatesCompativeisComACsp() throws IOException {
        Map<String, String> templates = templates();
        assertThat(templates).as("templates lidos do classpath")
                .containsKeys("templates/layout/base.html", "templates/portal/layout.html",
                        "templates/web/login.html", "templates/error/404.html")
                .hasSizeGreaterThanOrEqualTo(28);

        List<String> violacoes = new ArrayList<>();
        templates.forEach((caminho, html) -> problemas(html).forEach(p -> violacoes.add(caminho + " " + p)));

        assertThat(violacoes)
                .as("mova o código para static/js/app.js (ligado por data-*) e sirva o recurso pelo próprio app")
                .isEmpty();
    }

    @Test
    @DisplayName("as telas sem Bootstrap continuam sem ele (só os ícones), e as que usam carregam do app")
    void bootstrapSoOndeJaEraUsado() throws IOException {
        Map<String, String> templates = templates();
        String css = "@{/webjars/bootstrap/dist/css/bootstrap.min.css}";
        String icones = "@{/webjars/bootstrap-icons/font/bootstrap-icons.min.css}";

        for (String semBootstrap : List.of("web/login.html", "portal/identificacao.html",
                "portal/cadastro.html", "portal/ativar.html")) {
            assertThat(templates.get("templates/" + semBootstrap)).as(semBootstrap)
                    .contains(icones).doesNotContain("webjars/bootstrap/");
        }
        for (String comBootstrap : List.of("layout/base.html", "portal/layout.html",
                "error/403.html", "error/404.html", "error/500.html")) {
            assertThat(templates.get("templates/" + comBootstrap)).as(comBootstrap).contains(css, icones);
        }
        for (String comJsDoBootstrap : List.of("layout/base.html", "portal/layout.html")) {
            assertThat(templates.get("templates/" + comJsDoBootstrap)).as(comJsDoBootstrap)
                    .contains("@{/webjars/bootstrap/dist/js/bootstrap.bundle.min.js}");
        }
    }

    @Nested
    @DisplayName("o detector acha cada caso (para o teste acima não passar por engano)")
    class Detector {

        @ParameterizedTest
        @ValueSource(strings = {
                "<script>alert(1)</script>",
                "<script type=\"text/javascript\">x()</script>",
                "<SCRIPT>\nx()\n</SCRIPT>",
                "<script th:inline=\"javascript\">var a = [[${a}]];</script>",
                "<form onsubmit=\"return confirm('x')\">",
                "<input oninput='filtrar(this.value)'>",
                "<select class=\"x\"\n        onchange=\"f(this)\">",
                "<button th:onclick=\"|f(${id})|\">",
                "<button th:attr=\"onclick=${js}\">",
                "<a href=\"javascript:history.back()\">",
                "<a th:href=\"@{javascript:void(0)}\">",
                "<script src=\"https://cdn.jsdelivr.net/npm/bootstrap@5.3.3/dist/js/bootstrap.bundle.min.js\"></script>",
                "<link rel=\"stylesheet\" href=\"https://cdn.jsdelivr.net/npm/bootstrap@5.3.3/dist/css/bootstrap.min.css\">",
                "<link href=\"//fonts.googleapis.com/css\" rel=\"stylesheet\">",
                "<link th:href=\"@{https://cdn.exemplo.com/a.css}\" rel=\"stylesheet\">",
                "<img src=\"http://exemplo.com/logo.png\">",
                "<img class=\"logo\" th:src=\"@{//exemplo.com/logo.png}\">",
                "<!--/*/ <script>init()</script> /*/-->",
                "<form action=\"https://outro.com/coleta\" method=\"post\">",
                "<form method=\"post\" th:action=\"@{https://outro.com/coleta}\">",
                "<iframe src=\"https://www.youtube.com/embed/x\"></iframe>",
                "<video><source src=\"//cdn.exemplo.com/v.mp4\"></video>",
                "<style>@font-face{src:url(https://fonts.gstatic.com/x.woff2)}</style>",
                "<div style=\"background:url('//exemplo.com/fundo.png')\">",
                "<style>@import url(\"https://fonts.googleapis.com/css2?family=Inter\");</style>",
                "<style>@import 'https://exemplo.com/tema.css';</style>"
        })
        void acha(String html) {
            assertThat(problemas(html)).as(html).isNotEmpty();
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "<script th:src=\"@{/js/app.js}\"></script>",
                "<script src=\"/js/app.js\"></script>",
                "<script\n    th:src=\"@{/webjars/bootstrap/dist/js/bootstrap.bundle.min.js}\"></script>",
                "<link rel=\"stylesheet\" th:href=\"@{/webjars/bootstrap/dist/css/bootstrap.min.css}\">",
                "<html xmlns:th=\"http://www.thymeleaf.org\">",
                "<a href=\"https://github.com/engguilhermebraga\">GitHub</a>",
                "<form data-confirmar=\"Confirmar exclusão?\">",
                "<input data-filtro-tabela=\"tabelaClientes\" data-sem-resultado=\"noResults\">",
                "<p>Clique on = para continuar</p>",
                "<!-- <script>antigo()</script> e onclick=\"x\" num comentário -->",
                "<img th:src=\"@{/images/logo.png}\" alt=\"\">",
                "<!--/* comentário do Thymeleaf que some na renderização: <script>x()</script> */-->",
                "<form th:action=\"@{/portal/login}\" method=\"post\">",
                "<div style=\"background:url('/images/fundo.png')\">",
                "<style>.a{background:url(data:image/svg+xml;base64,AAAA)}</style>"
        })
        void naoAcusaOQueAPoliticaPermite(String html) {
            assertThat(problemas(html)).as(html).isEmpty();
        }

        @Test
        @DisplayName("a linha informada é a do problema, mesmo depois de um comentário de várias linhas")
        void informaALinha() {
            String html = "<html>\n<!-- comentário\n de duas linhas -->\n<p>ok</p>\n<script>x()</script>\n";
            assertThat(problemas(html)).containsExactly("linha 5: <script> sem src: <script>");
        }
    }
}
