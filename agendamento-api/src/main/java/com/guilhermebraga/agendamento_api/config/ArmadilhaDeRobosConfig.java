package com.guilhermebraga.agendamento_api.config;

import com.guilhermebraga.agendamento_api.security.ArmadilhaDeRobos;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.Duration;

/**
 * Armadilhas contra robôs dos formulários públicos ({@link ArmadilhaDeRobos}). Hoje só o cadastro
 * do portal, com o tempo mínimo de {@code agendamento.portal.cadastro-tempo-minimo}
 * ({@code AGENDAMENTO_PORTAL_CADASTRO_TEMPO_MINIMO}, padrão 3 s).
 */
@Configuration
public class ArmadilhaDeRobosConfig {

    /** Nome do formulário de cadastro do portal (forma o atributo da sessão). */
    public static final String CADASTRO_DO_PORTAL = "cadastroDoPortal";

    private static final String PROPRIEDADE_TEMPO_MINIMO = "agendamento.portal.cadastro-tempo-minimo";
    private static final Duration TEMPO_MINIMO_PADRAO = Duration.ofSeconds(3);

    @Bean
    ArmadilhaDeRobos armadilhaDoCadastroDoPortal(
            @Value("${" + PROPRIEDADE_TEMPO_MINIMO + ":3s}") Duration tempoMinimo) {
        // Variável definida, mas vazia: vale o padrão
        return new ArmadilhaDeRobos(CADASTRO_DO_PORTAL, PROPRIEDADE_TEMPO_MINIMO,
                tempoMinimo != null ? tempoMinimo : TEMPO_MINIMO_PADRAO, Clock.systemUTC());
    }
}
