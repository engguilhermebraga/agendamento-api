package com.guilhermebraga.agendamento_api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Classe principal da aplicação Agendamento API.
 * <p>
 * A anotação @SpringBootApplication combina três anotações:
 * - @Configuration: marca como fonte de beans Spring
 * - @EnableAutoConfiguration: ativa a configuração automática
 * - @ComponentScan: escaneia os componentes do pacote raiz
 *
 * @author Guilherme Braga
 */
@SpringBootApplication
@ConfigurationPropertiesScan // registra as classes @ConfigurationProperties (ex.: HorarioFuncionamento)
public class AgendamentoApiApplication {


    public static void main(String[] args) {
        SpringApplication.run(AgendamentoApiApplication.class, args);
    }
}