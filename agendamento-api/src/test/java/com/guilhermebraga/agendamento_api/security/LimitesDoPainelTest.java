package com.guilhermebraga.agendamento_api.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("LimitesDoPainel — login da equipe (painel e API)")
class LimitesDoPainelTest {

    @Test
    @DisplayName("usuário sem diferenciar maiúsculas; exceção do IP limpo; acerto destrava o usuário")
    void regrasDoLogin() {
        LimitesDoPainel limites = new LimitesDoPainel("3/15m", "4/1h");
        for (int i = 0; i < 4; i++) {
            assertThat(limites.tentarLogin("10.9.0." + i, i % 2 == 0 ? "Admin" : "admin ")).isEmpty();
        }
        assertThat(limites.tentarLogin("10.9.0.0", "admin")).as("IP que já errou").isPresent();
        assertThat(limites.tentarLogin("10.9.0.50", "ADMIN")).as("IP limpo").isEmpty();
        limites.loginAceito("10.9.0.50", "ADMIN");
        assertThat(limites.tentarLogin("10.9.0.0", "admin")).as("destravado").isEmpty();

        for (int i = 0; i < 3; i++) {
            limites.tentarLogin("10.9.1.1", "intruso" + i);
        }
        assertThat(limites.tentarLogin("10.9.1.1", "admin")).as("IP bloqueado").isPresent();
    }

    @Test
    @DisplayName("configuração inválida impede a aplicação de subir, citando a propriedade")
    void configuracaoInvalida() {
        assertThatThrownBy(() -> new LimitesDoPainel("10/15m", "vinte"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("agendamento.limite.painel.login-usuario");
    }
}
