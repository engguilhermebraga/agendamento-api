package com.guilhermebraga.agendamento_api.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.Ordered;
import org.springframework.mock.env.MockEnvironment;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;

@DisplayName("Configuração — checagem das variáveis do banco no perfil prod")
class ConfiguracaoDoBancoNoProdTest {

    private static final String URL = "jdbc:mysql://banco-secreto:3306/agendamento_db";
    private static final String USUARIO = "usuario-do-banco";
    private static final String SENHA = "senha-super-secreta-123";

    private static Map<String, String> tudoPresente() {
        Map<String, String> variaveis = new HashMap<>();
        variaveis.put("DB_URL", URL);
        variaveis.put("DB_USER", USUARIO);
        variaveis.put("DB_PASSWORD", SENHA);
        return variaveis;
    }

    private static void validar(Map<String, String> variaveis) {
        ConfiguracaoDoBancoNoProd.validar(variaveis::get);
    }

    /** Nenhum valor configurado pode aparecer na mensagem de erro. */
    private static void semValores(String mensagem) {
        assertThat(mensagem).doesNotContain(URL, "banco-secreto", USUARIO, SENHA);
    }

    @Test
    @DisplayName("tudo presente e DB_URL com jdbc: → passa")
    void tudoPresentePassa() {
        assertThatCode(() -> validar(tudoPresente())).doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "DB_URL = \"{0}\"")
    @NullSource
    @ValueSource(strings = {"", "   "})
    @DisplayName("DB_URL ausente ou vazia → diz que falta só DB_URL")
    void faltaDbUrl(String valor) {
        Map<String, String> variaveis = tudoPresente();
        variaveis.put("DB_URL", valor);

        assertThatIllegalStateException().isThrownBy(() -> validar(variaveis))
                .satisfies(e -> {
                    assertThat(e.getMessage()).contains("ausentes ou vazias: DB_URL.")
                            .doesNotContain("ausentes ou vazias: DB_URL,")
                            .doesNotContain("precisa começar com");
                    semValores(e.getMessage());
                });
    }

    @ParameterizedTest(name = "DB_USER = \"{0}\"")
    @NullSource
    @ValueSource(strings = {"", "   "})
    @DisplayName("DB_USER ausente ou vazia → diz que falta só DB_USER")
    void faltaDbUser(String valor) {
        Map<String, String> variaveis = tudoPresente();
        variaveis.put("DB_USER", valor);

        assertThatIllegalStateException().isThrownBy(() -> validar(variaveis))
                .satisfies(e -> {
                    assertThat(e.getMessage()).contains("ausentes ou vazias: DB_USER.");
                    semValores(e.getMessage());
                });
    }

    @ParameterizedTest(name = "DB_PASSWORD = \"{0}\"")
    @NullSource
    @ValueSource(strings = {"", "   "})
    @DisplayName("DB_PASSWORD ausente ou vazia → diz que falta só DB_PASSWORD")
    void faltaDbPassword(String valor) {
        Map<String, String> variaveis = tudoPresente();
        variaveis.put("DB_PASSWORD", valor);

        assertThatIllegalStateException().isThrownBy(() -> validar(variaveis))
                .satisfies(e -> {
                    assertThat(e.getMessage()).contains("ausentes ou vazias: DB_PASSWORD.");
                    semValores(e.getMessage());
                });
    }

    @Test
    @DisplayName("as três ausentes → lista as três")
    void faltamTodas() {
        assertThatIllegalStateException().isThrownBy(() -> validar(Map.of()))
                .withMessageContaining("ausentes ou vazias: DB_URL, DB_USER, DB_PASSWORD.");
    }

    @Test
    @DisplayName("DB_URL sem jdbc: → diz que precisa começar com jdbc:, sem mostrar a URL")
    void urlSemJdbc() {
        Map<String, String> variaveis = tudoPresente();
        variaveis.put("DB_URL", "mysql://banco-secreto:3306/agendamento_db");

        assertThatIllegalStateException().isThrownBy(() -> validar(variaveis))
                .satisfies(e -> {
                    assertThat(e.getMessage()).contains("DB_URL precisa começar com \"jdbc:\"")
                            .doesNotContain("ausentes ou vazias");
                    semValores(e.getMessage());
                });
    }

    @Test
    @DisplayName("DB_URL sem jdbc: e DB_PASSWORD faltando → as duas coisas na mesma mensagem")
    void urlSemJdbcESenhaFaltando() {
        Map<String, String> variaveis = tudoPresente();
        variaveis.put("DB_URL", "mysql://banco-secreto:3306/agendamento_db");
        variaveis.remove("DB_PASSWORD");

        assertThatIllegalStateException().isThrownBy(() -> validar(variaveis))
                .withMessageContaining("ausentes ou vazias: DB_PASSWORD;")
                .withMessageContaining("DB_URL precisa começar com \"jdbc:\"");
    }

    // ===== Perfis =====

    private static MockEnvironment ambiente(String... perfisAtivos) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(perfisAtivos);
        return env;
    }

    private static void processar(MockEnvironment env) {
        new ConfiguracaoDoBancoNoProd().postProcessEnvironment(env, new SpringApplication());
    }

    @Test
    @DisplayName("perfil prod sem as variáveis → para")
    void prodSemVariaveisPara() {
        assertThatIllegalStateException().isThrownBy(() -> processar(ambiente("prod")))
                .withMessageContaining("DB_URL, DB_USER, DB_PASSWORD");
    }

    @Test
    @DisplayName("sem perfil ativo vale o padrão prod → também para")
    void perfilPadraoProdPara() {
        MockEnvironment env = ambiente();
        env.setDefaultProfiles("prod");

        assertThatIllegalStateException().isThrownBy(() -> processar(env))
                .withMessageContaining("DB_URL, DB_USER, DB_PASSWORD");
    }

    @Test
    @DisplayName("perfil prod com as três variáveis → sobe")
    void prodComVariaveisPassa() {
        MockEnvironment env = ambiente("prod");
        tudoPresente().forEach(env::setProperty);

        assertThatCode(() -> processar(env)).doesNotThrowAnyException();
    }

    // ===== Valores com ${...} (regressão: a senha não pode vazar na mensagem do Spring) =====

    @Test
    @DisplayName("senha com ${...} não resolvido (ex.: abc${2024}) → passa, como o datasource aceitava")
    void senhaComPlaceholderNaoResolvidoPassa() {
        MockEnvironment env = ambiente("prod");
        tudoPresente().forEach(env::setProperty);
        env.setProperty("DB_PASSWORD", "abc${naoexiste}");
        env.setProperty("DB_USER", "usuario${2024}");

        assertThatCode(() -> processar(env)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("DB_URL apontando para outra variável com ${...} → resolve como o Spring faria")
    void urlComReferenciaResolvivel() {
        MockEnvironment env = ambiente("prod");
        tudoPresente().forEach(env::setProperty);
        env.setProperty("URL_REAL", URL);
        env.setProperty("DB_URL", "${URL_REAL}");

        assertThatCode(() -> processar(env)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("referência circular em ${...} → para dizendo a variável, sem o valor nem a exceção original")
    void referenciaCircularSemValor() {
        MockEnvironment env = ambiente("prod");
        tudoPresente().forEach(env::setProperty);
        env.setProperty("DB_PASSWORD", "segredo-${DB_PASSWORD}-circular");

        assertThatIllegalStateException().isThrownBy(() -> processar(env))
                .satisfies(e -> {
                    assertThat(e.getMessage()).contains("o valor de DB_PASSWORD")
                            .doesNotContain("segredo", "circular");
                    assertThat(e.getCause()).as("a causa traria o valor").isNull();
                });
    }

    @ParameterizedTest(name = "perfil {0}")
    @ValueSource(strings = {"dev", "test"})
    @DisplayName("dev e test sem as variáveis → nada muda")
    void devETestNaoChecam(String perfil) {
        assertThatCode(() -> processar(ambiente(perfil))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("roda depois dos arquivos de configuração (quando os perfis já estão decididos)")
    void rodaPorUltimo() {
        assertThat(new ConfiguracaoDoBancoNoProd().getOrder()).isEqualTo(Ordered.LOWEST_PRECEDENCE);
    }

    // ===== Inicialização real =====

    @Configuration(proxyBeanMethods = false)
    static class ContextoVazio {
    }

    /**
     * Sobe o Spring de verdade com o perfil prod. Só para se a checagem estiver registrada no
     * {@code META-INF/spring.factories} e rodar depois da escolha dos perfis; sem isso, o contexto
     * vazio subiria sem erro. Os argumentos de linha de comando têm prioridade sobre as variáveis
     * de ambiente da máquina, então o teste não depende de quem o roda.
     */
    private static Throwable subirNoProd(String... argumentos) {
        SpringApplication app = new SpringApplication(ContextoVazio.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        app.setAdditionalProfiles("prod");
        Throwable erro = catchThrowable(() -> app.run(argumentos).close());
        assertThat(erro).as("a aplicação deveria parar na inicialização").isNotNull();
        return NestedExceptionUtils.getMostSpecificCause(erro);
    }

    @Test
    @DisplayName("SpringApplication no prod sem DB_USER e DB_PASSWORD para antes do banco, dizendo quais faltam")
    void inicializacaoRealParaComMensagem() {
        Throwable causa = subirNoProd("--DB_URL=" + URL, "--DB_USER=", "--DB_PASSWORD=");

        assertThat(causa).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ausentes ou vazias: DB_USER, DB_PASSWORD.");
        semValores(causa.getMessage());
    }

    @Test
    @DisplayName("SpringApplication no prod com senha abc${...} não resolvida → sobe normalmente")
    void inicializacaoRealComSenhaComPlaceholder() {
        SpringApplication app = new SpringApplication(ContextoVazio.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        app.setAdditionalProfiles("prod");

        assertThatCode(() -> app.run("--DB_URL=" + URL, "--DB_USER=" + USUARIO,
                "--DB_PASSWORD=abc${naoexiste}").close()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("SpringApplication no prod com DB_URL sem jdbc: para dizendo isso")
    void inicializacaoRealUrlSemJdbc() {
        Throwable causa = subirNoProd("--DB_URL=mysql://banco-secreto:3306/agendamento_db",
                "--DB_USER=" + USUARIO, "--DB_PASSWORD=" + SENHA);

        assertThat(causa).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DB_URL precisa começar com \"jdbc:\"");
        semValores(causa.getMessage());
    }
}
