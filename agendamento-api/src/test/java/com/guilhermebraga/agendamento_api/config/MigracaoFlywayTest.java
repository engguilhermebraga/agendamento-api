package com.guilhermebraga.agendamento_api.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * O esquema do banco vem das migrações do Flyway, e o Hibernate só confere se ele bate
 * com as entidades ({@code ddl-auto=validate}): se divergir, o contexto nem sobe.
 */
@SpringBootTest
@DisplayName("Flyway — esquema criado pelas migrações")
class MigracaoFlywayTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Environment environment;

    @Test
    @DisplayName("a V1 rodou com sucesso e o Hibernate só valida o esquema")
    void migracoesAplicadas() {
        List<String> versoes = jdbc.queryForList(
                // a primeira linha (sem versão) só registra a criação da própria tabela de histórico
                "select \"version\" from \"flyway_schema_history\" where \"success\" = true"
                        + " and \"version\" is not null order by \"installed_rank\"",
                String.class);

        assertThat(versoes).startsWith("1");
        assertThat(environment.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
    }

    @Test
    @DisplayName("as quatro tabelas existem")
    void tabelasCriadas() {
        for (String tabela : List.of("clientes", "profissionais", "servicos", "agendamentos")) {
            Integer total = jdbc.queryForObject("select count(*) from " + tabela, Integer.class);
            assertThat(total).as("tabela %s", tabela).isNotNull();
        }
    }
}
