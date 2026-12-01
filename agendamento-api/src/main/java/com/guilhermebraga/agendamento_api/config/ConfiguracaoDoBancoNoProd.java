package com.guilhermebraga.agendamento_api.config;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Profiles;
import org.springframework.core.env.PropertyResolver;
import org.springframework.core.env.PropertySourcesPropertyResolver;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * Confere, no perfil {@code prod}, as variáveis de ambiente do banco ({@code DB_URL}, {@code DB_USER}
 * e {@code DB_PASSWORD}) antes de o Spring criar qualquer bean.
 * <p>
 * Sem essa checagem, a falta de uma delas só aparece depois, como {@code 'url' must start with "jdbc"}
 * ou {@code Access denied}, sem dizer qual variável está faltando. Aqui a aplicação para logo na
 * inicialização, com uma mensagem que lista exatamente as variáveis ausentes ou vazias, e avisa se
 * {@code DB_URL} não começa com {@code jdbc:}. Os valores nunca entram na mensagem.
 * <p>
 * Roda depois do processamento dos arquivos de configuração (ordem mais baixa), quando os perfis já
 * foram decididos; sem perfil ativo vale o padrão {@code prod} ({@code spring.profiles.default}).
 * Nos perfis {@code dev} e {@code test} não faz nada. Registrado em {@code META-INF/spring.factories}.
 */
public class ConfiguracaoDoBancoNoProd implements EnvironmentPostProcessor, Ordered {

    static final String DB_URL = "DB_URL";
    static final String DB_USER = "DB_USER";
    static final String DB_PASSWORD = "DB_PASSWORD";

    private static final Profiles PERFIL_PROD = Profiles.of("prod");
    private static final String PREFIXO_JDBC = "jdbc:";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!environment.acceptsProfiles(PERFIL_PROD)) {
            return;
        }
        // Não usa environment.getProperty: ele falha em ${...} não resolvido dentro do valor (ex.: a
        // senha "abc${2024}") com uma mensagem que traz o valor. Como o Spring faz ao montar o
        // datasource, resolve o que der e deixa o resto como está.
        PropertySourcesPropertyResolver resolvedor =
                new PropertySourcesPropertyResolver(environment.getPropertySources());
        resolvedor.setIgnoreUnresolvableNestedPlaceholders(true);
        validar(nome -> lerSemExporValor(resolvedor, nome));
    }

    /**
     * Lê a variável e, se a resolução de {@code ${...}} falhar mesmo assim (ex.: referência circular),
     * para com uma mensagem só com o nome. A exceção original não é encadeada porque traz o valor.
     */
    static String lerSemExporValor(PropertyResolver resolvedor, String nome) {
        try {
            return resolvedor.getProperty(nome);
        } catch (RuntimeException e) {
            throw new IllegalStateException("Configuração do banco inválida no perfil prod: o valor de " + nome
                    + " tem uma referência ${...} que não pôde ser resolvida. Confira a variável de ambiente.");
        }
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    /**
     * Valida as variáveis do banco lidas por {@code variavel} (nome → valor, ou {@code null} se ausente).
     *
     * @throws IllegalStateException com a lista do que falta ou está errado, sem nenhum valor
     */
    static void validar(UnaryOperator<String> variavel) {
        List<String> faltando = new ArrayList<>();
        for (String nome : List.of(DB_URL, DB_USER, DB_PASSWORD)) {
            String valor = variavel.apply(nome);
            if (valor == null || valor.isBlank()) {
                faltando.add(nome);
            }
        }

        List<String> problemas = new ArrayList<>();
        if (!faltando.isEmpty()) {
            problemas.add("variáveis de ambiente ausentes ou vazias: " + String.join(", ", faltando));
        }
        String url = variavel.apply(DB_URL);
        if (url != null && !url.isBlank() && !url.startsWith(PREFIXO_JDBC)) {
            problemas.add(DB_URL + " precisa começar com \"" + PREFIXO_JDBC
                    + "\" (ex.: jdbc:mysql://host:3306/agendamento_db)");
        }

        if (!problemas.isEmpty()) {
            throw new IllegalStateException("Configuração do banco incompleta no perfil prod: "
                    + String.join("; ", problemas)
                    + ". Defina DB_URL, DB_USER e DB_PASSWORD para subir a aplicação.");
        }
    }
}
