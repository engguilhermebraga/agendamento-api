package com.guilhermebraga.agendamento_api.config;

import com.guilhermebraga.agendamento_api.security.ArmadilhaDeRobos;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tempo mínimo do cadastro do portal lido de {@code agendamento.portal.cadastro-tempo-minimo}, com a
 * mesma conversão de texto para duração ("3s", "1m") que a aplicação usa ao subir.
 */
@DisplayName("ArmadilhaDeRobosConfig — tempo mínimo do cadastro do portal pela configuração")
class ArmadilhaDeRobosConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(contexto -> contexto.getBeanFactory()
                    .setConversionService(ApplicationConversionService.getSharedInstance()))
            .withUserConfiguration(ArmadilhaDeRobosConfig.class);

    private static Duration tempoMinimo(org.springframework.context.ApplicationContext contexto) {
        return contexto.getBean(ArmadilhaDeRobos.class).tempoMinimo();
    }

    @Test
    @DisplayName("sem a variável: 3 s")
    void padrao() {
        runner.run(contexto -> assertThat(tempoMinimo(contexto)).isEqualTo(Duration.ofSeconds(3)));
    }

    @Test
    @DisplayName("variável definida, mas vazia (ex.: AGENDAMENTO_PORTAL_CADASTRO_TEMPO_MINIMO= no .env): 3 s")
    void vazia() {
        runner.withPropertyValues("agendamento.portal.cadastro-tempo-minimo=")
                .run(contexto -> assertThat(tempoMinimo(contexto)).isEqualTo(Duration.ofSeconds(3)));
    }

    @Test
    @DisplayName("valor com unidade chega à armadilha; 0 desliga a conferência do tempo")
    void valorConfigurado() {
        runner.withPropertyValues("agendamento.portal.cadastro-tempo-minimo=10s")
                .run(contexto -> assertThat(tempoMinimo(contexto)).isEqualTo(Duration.ofSeconds(10)));
        runner.withPropertyValues("agendamento.portal.cadastro-tempo-minimo=0")
                .run(contexto -> assertThat(tempoMinimo(contexto)).isZero());
    }

    @Test
    @DisplayName("número sem unidade (\"3\" = 3 ms) impede a aplicação de subir, dizendo qual propriedade corrigir")
    void semUnidadeNaoSobe() {
        runner.withPropertyValues("agendamento.portal.cadastro-tempo-minimo=3")
                .run(contexto -> assertThat(contexto).getFailure()
                        .rootCause()
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("agendamento.portal.cadastro-tempo-minimo")
                        .hasMessageContaining("ex.: 3s"));
    }
}
