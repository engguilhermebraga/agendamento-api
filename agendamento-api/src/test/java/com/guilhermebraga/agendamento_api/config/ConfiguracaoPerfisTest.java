package com.guilhermebraga.agendamento_api.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.*;

/**
 * Garante a separação dos perfis nos arquivos de {@code src/main/resources}.
 * <p>
 * Os arquivos são lidos do disco porque, no classpath dos testes, o
 * {@code application.properties} de {@code src/test/resources} sobrepõe o principal.
 */
@DisplayName("Configuração — separação dos perfis dev e prod")
class ConfiguracaoPerfisTest {

    /** O Surefire define {@code basedir}; numa IDE, o diretório atual costuma ser o módulo. */
    private static final Path RESOURCES =
            Path.of(System.getProperty("basedir", "."), "src", "main", "resources");

    private static Properties carregar(String arquivo) throws IOException {
        Path caminho = RESOURCES.resolve(arquivo);
        assertThat(caminho).as("arquivo %s", arquivo).exists();
        Properties props = new Properties();
        try (Reader reader = Files.newBufferedReader(caminho, StandardCharsets.UTF_8)) {
            props.load(reader);
        }
        return props;
    }

    @Test
    @DisplayName("base: não ativa perfil nem define banco ou console H2")
    void baseNaoFixaPerfil() throws IOException {
        Properties base = carregar("application.properties");

        assertThat(base).doesNotContainKey("spring.profiles.active");
        // Sem perfil, vale o prod (exige DB_URL e JWT_SECRET) e não um H2 descartável
        assertThat(base.getProperty("spring.profiles.default")).isEqualTo("prod");
        assertThat(base).doesNotContainKey("spring.datasource.url");
        assertThat(base.getProperty("spring.h2.console.enabled", "false")).isEqualTo("false");
        assertThat(base.getProperty("spring.jpa.show-sql", "false")).isEqualTo("false");
    }

    @Test
    @DisplayName("base: redirecionamentos relativos, para a CSP (form-action 'self') não recusar um http:// atrás de proxy")
    void baseComRedirecionamentoRelativo() throws IOException {
        Properties base = carregar("application.properties");

        assertThat(base.getProperty("server.tomcat.use-relative-redirects")).isEqualTo("true");
    }

    @Test
    @DisplayName("dev: H2 em memória e console H2 ligado")
    void devUsaH2() throws IOException {
        Properties dev = carregar("application-dev.properties");

        assertThat(dev.getProperty("spring.datasource.url")).startsWith("jdbc:h2:mem:");
        assertThat(dev.getProperty("spring.h2.console.enabled")).isEqualTo("true");
    }

    @Test
    @DisplayName("prod: credenciais só por variável de ambiente e console H2 desligado")
    void prodSoComVariaveisDeAmbiente() throws IOException {
        Properties prod = carregar("application-prod.properties");

        assertThat(prod.getProperty("spring.datasource.url")).isEqualTo("${DB_URL}");
        assertThat(prod.getProperty("spring.datasource.username")).isEqualTo("${DB_USER}");
        assertThat(prod.getProperty("spring.datasource.password")).isEqualTo("${DB_PASSWORD}");
        assertThat(prod.getProperty("spring.h2.console.enabled")).isEqualTo("false");
        assertThat(prod).doesNotContainKey("spring.profiles.active");
    }

    @Test
    @DisplayName("esquema só pelo Flyway: Hibernate apenas valida, em todos os perfis")
    void esquemaSoPeloFlyway() throws IOException {
        assertThat(carregar("application.properties").getProperty("spring.jpa.hibernate.ddl-auto"))
                .isEqualTo("validate");
        // Nenhum perfil volta a deixar o Hibernate criar ou alterar tabelas
        assertThat(carregar("application-dev.properties")).doesNotContainKey("spring.jpa.hibernate.ddl-auto");
        Properties prod = carregar("application-prod.properties");
        assertThat(prod).doesNotContainKey("spring.jpa.hibernate.ddl-auto");
        // Banco já criado pelo Hibernate (antes do Flyway) é marcado como V1, sem recriar tabelas
        assertThat(prod.getProperty("spring.flyway.baseline-on-migrate")).isEqualTo("true");
        assertThat(prod.getProperty("spring.flyway.baseline-version")).isEqualTo("1");
        assertThat(RESOURCES.resolve("db/migration/V1__esquema_inicial.sql")).exists();
    }

    @Test
    @DisplayName("logback: SQL e valores dos parâmetros só são logados no perfil dev")
    void logDeSqlSoEmDev() throws Exception {
        Document doc = DocumentBuilderFactory.newInstance()
                .newDocumentBuilder()
                .parse(RESOURCES.resolve("logback-spring.xml").toFile());

        NodeList loggers = doc.getElementsByTagName("logger");
        int encontrados = 0;
        for (int i = 0; i < loggers.getLength(); i++) {
            Element logger = (Element) loggers.item(i);
            String nome = logger.getAttribute("name");
            if (nome.equals("org.hibernate.SQL") || nome.startsWith("org.hibernate.orm.jdbc.bind")) {
                encontrados++;
                Node pai = logger.getParentNode();
                assertThat(pai.getNodeName()).as("logger %s", nome).isEqualTo("springProfile");
                assertThat(((Element) pai).getAttribute("name")).as("perfil do logger %s", nome).isEqualTo("dev");
            }
        }
        assertThat(encontrados).isEqualTo(2);
    }

    /**
     * Resolve {@code app.cors.allowed-origins} como o Spring faria: variáveis de ambiente para os
     * placeholders e o arquivo do perfil por cima do {@code application.properties}.
     */
    private static String origensCors(Map<String, Object> variaveis, String arquivoDoPerfil) throws IOException {
        MutablePropertySources fontes = new MutablePropertySources();
        fontes.addLast(new MapPropertySource("variaveis", variaveis));
        fontes.addLast(new PropertiesPropertySource("perfil", carregar(arquivoDoPerfil)));
        fontes.addLast(new PropertiesPropertySource("base", carregar("application.properties")));
        return new PropertySourcesPropertyResolver(fontes).getProperty("app.cors.allowed-origins");
    }

    @Test
    @DisplayName("CORS: dev libera http://localhost:3000 por padrão; prod, sem CORS_ALLOWED_ORIGINS, nenhuma origem")
    void corsPorPerfil() throws IOException {
        assertThat(origensCors(Map.of(), "application-dev.properties")).isEqualTo("http://localhost:3000");
        assertThat(origensCors(Map.of(), "application-prod.properties")).isEmpty();

        // A variável troca a lista nos dois perfis
        Map<String, Object> variaveis = Map.of("CORS_ALLOWED_ORIGINS", "https://app.exemplo.com.br,https://b.exemplo.com.br");
        assertThat(origensCors(variaveis, "application-dev.properties"))
                .isEqualTo("https://app.exemplo.com.br,https://b.exemplo.com.br");
        assertThat(origensCors(variaveis, "application-prod.properties"))
                .isEqualTo("https://app.exemplo.com.br,https://b.exemplo.com.br");

        // Documentada no prod e repassada ao container pelo docker compose
        assertThat(Files.readString(RESOURCES.resolve("application-prod.properties"))).contains("CORS_ALLOWED_ORIGINS");
        Path modulo = Path.of(System.getProperty("basedir", "."));
        assertThat(Files.readString(modulo.resolve("../docker-compose.yml")))
                .contains("CORS_ALLOWED_ORIGINS: ${CORS_ALLOWED_ORIGINS:-}");
    }

    @Test
    @DisplayName("JWT: sem JWT_EXPIRATION_MS o token vale 1 h, no app, no docker compose e no .env.example")
    void validadePadraoDoJwt() throws IOException {
        MutablePropertySources fontes = new MutablePropertySources();
        fontes.addLast(new PropertiesPropertySource("base", carregar("application.properties")));
        assertThat(new PropertySourcesPropertyResolver(fontes).getProperty("jwt.expiration-ms")).isEqualTo("3600000");

        Path modulo = Path.of(System.getProperty("basedir", "."));
        assertThat(Files.readString(modulo.resolve("../docker-compose.yml")))
                .contains("JWT_EXPIRATION_MS: ${JWT_EXPIRATION_MS:-3600000}");
        // Por linha, para não depender do fim de linha do checkout (LF ou CRLF)
        assertThat(Files.readAllLines(modulo.resolve("../.env.example"), StandardCharsets.UTF_8))
                .contains("JWT_EXPIRATION_MS=3600000")
                .doesNotContain("JWT_EXPIRATION_MS=86400000");
    }

    /** Resolve uma propriedade como o Spring: variáveis de ambiente, o arquivo do perfil (se houver) e o base. */
    private static String resolver(String chave, Map<String, Object> variaveis, String... arquivosDoPerfil) throws IOException {
        MutablePropertySources fontes = new MutablePropertySources();
        fontes.addLast(new MapPropertySource("variaveis", variaveis));
        for (String arquivo : arquivosDoPerfil) {
            fontes.addLast(new PropertiesPropertySource(arquivo, carregar(arquivo)));
        }
        fontes.addLast(new PropertiesPropertySource("base", carregar("application.properties")));
        return new PropertySourcesPropertyResolver(fontes).getProperty(chave);
    }

    @Test
    @DisplayName("documentação da API: desligada sem perfil e no prod, ligada no dev, e a variável liga ou desliga")
    void documentacaoDaApiPorPerfil() throws IOException {
        for (String chave : List.of("springdoc.api-docs.enabled", "springdoc.swagger-ui.enabled")) {
            assertThat(resolver(chave, Map.of())).as("%s sem perfil", chave).isEqualTo("false");
            assertThat(resolver(chave, Map.of(), "application-prod.properties")).as("%s no prod", chave).isEqualTo("false");
            assertThat(resolver(chave, Map.of(), "application-dev.properties")).as("%s no dev", chave).isEqualTo("true");
            assertThat(resolver(chave, Map.of("AGENDAMENTO_DOCUMENTACAO_API", "true"), "application-prod.properties"))
                    .as("%s no prod com a variável", chave).isEqualTo("true");
            assertThat(resolver(chave, Map.of("AGENDAMENTO_DOCUMENTACAO_API", "false"), "application-dev.properties"))
                    .as("%s no dev com a variável", chave).isEqualTo("false");
        }

        Path modulo = Path.of(System.getProperty("basedir", "."));
        assertThat(Files.readString(modulo.resolve("../docker-compose.yml")))
                .contains("AGENDAMENTO_DOCUMENTACAO_API: ${AGENDAMENTO_DOCUMENTACAO_API:-false}");
        assertThat(Files.readAllLines(modulo.resolve("../.env.example"), StandardCharsets.UTF_8))
                .contains("AGENDAMENTO_DOCUMENTACAO_API=false");
    }

    @Test
    @DisplayName("teste de restauração do backup usa a mesma imagem do MySQL do docker-compose.yml")
    void restauracaoComAMesmaImagemDoMySql() throws IOException {
        Path modulo = Path.of(System.getProperty("basedir", "."));
        Matcher imagem = Pattern.compile("(?m)^\\s+image: (mysql:\\S+)$")
                .matcher(Files.readString(modulo.resolve("../docker-compose.yml")));
        assertThat(imagem.find()).as("imagem do MySQL no docker-compose.yml").isTrue();

        assertThat(Files.readString(modulo.resolve("../deploy/testar-restauracao.sh")))
                .contains("imagem=\"${MYSQL_IMAGEM:-" + imagem.group(1) + "}\"");
    }

    @Test
    @DisplayName("Docker: a JVM roda no fuso da clínica (sem isso o container fica em UTC e as regras de horário erram)")
    void dockerComFusoDaClinica() throws IOException {
        Path modulo = Path.of(System.getProperty("basedir", "."));
        assertThat(Files.readString(modulo.resolve("Dockerfile"))).contains("ENV TZ=America/Sao_Paulo");
        assertThat(Files.readString(modulo.resolve("../docker-compose.yml"))).contains("TZ: ${TZ:-America/Sao_Paulo}");
    }
}
