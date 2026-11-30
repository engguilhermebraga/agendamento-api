package com.guilhermebraga.agendamento_api.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("LimitesDoPortal — regras de login, cadastro e ativação")
class LimitesDoPortalTest {

    private final LimitesDoPortal limites = new LimitesDoPortal("3/15m", "5/1h", "2/1h", "2/15m");

    @Test
    @DisplayName("login: 3 erros por IP bloqueiam o 4º; login certo não conta")
    void loginPorIp() {
        assertThat(limites.tentarLogin("1.1.1.1", "a@x.com")).isEmpty();
        limites.loginAceito("1.1.1.1", "a@x.com");
        for (int i = 0; i < 3; i++) {
            assertThat(limites.tentarLogin("1.1.1.1", "erro" + i + "@x.com")).isEmpty();
        }
        assertThat(limites.tentarLogin("1.1.1.1", "a@x.com")).isPresent();
        assertThat(limites.tentarLogin("2.2.2.2", "a@x.com")).as("outro IP segue livre").isEmpty();
    }

    @Test
    @DisplayName("login: 5 erros no mesmo e-mail (de IPs diferentes, sem diferenciar maiúsculas) bloqueiam o e-mail")
    void loginPorEmail() {
        for (int i = 0; i < 5; i++) {
            assertThat(limites.tentarLogin("10.0.0." + i, i % 2 == 0 ? "Vitima@X.com " : "vitima@x.com")).isEmpty();
        }
        assertThat(limites.tentarLogin("10.0.0.0", "vitima@x.com")).as("IP que já errou: bloqueado").isPresent();
        assertThat(limites.tentarLogin("10.0.0.0", "outra1@x.com"))
                .as("a recusa pelo e-mail não gastou tentativa do IP").isEmpty();
        assertThat(limites.tentarLogin("10.0.0.0", "outra2@x.com")).isEmpty();
    }

    @Test
    @DisplayName("e-mail bloqueado: IP sem erros na janela ainda tenta uma vez (o dono não fica trancado para fora)")
    void emailBloqueadoAceitaIpLimpo() {
        for (int i = 0; i < 5; i++) {
            limites.tentarLogin("10.0.6." + i, "trancado@x.com");
        }
        assertThat(limites.tentarLogin("10.0.6.0", "trancado@x.com")).as("atacante").isPresent();

        assertThat(limites.tentarLogin("192.168.0.10", "trancado@x.com")).as("IP limpo: uma tentativa").isEmpty();
        assertThat(limites.tentarLogin("192.168.0.10", "trancado@x.com")).as("errou: agora não é mais limpo").isPresent();

        assertThat(limites.tentarLogin("192.168.0.20", "trancado@x.com")).isEmpty();
        limites.loginAceito("192.168.0.20", "trancado@x.com"); // o dono acertou: o e-mail destrava
        assertThat(limites.tentarLogin("10.0.6.1", "trancado@x.com")).isEmpty();
    }

    @Test
    @DisplayName("login certo zera o contador do e-mail")
    void loginCertoZeraEmail() {
        for (int i = 0; i < 4; i++) {
            limites.tentarLogin("10.0.1." + i, "cliente@x.com");
        }
        limites.tentarLogin("10.0.1.50", "cliente@x.com");
        limites.loginAceito("10.0.1.50", "cliente@x.com");
        for (int i = 0; i < 5; i++) {
            assertThat(limites.tentarLogin("10.0.2." + i, "cliente@x.com")).isEmpty();
        }
    }

    @Test
    @DisplayName("e-mail enorme vira uma chave curta (não ocupa memória à toa) e e-mail nulo não quebra")
    void emailEnormeOuNulo() {
        String enorme = "a".repeat(10_000);
        for (int i = 0; i < 5; i++) {
            limites.tentarLogin("10.0.3." + i, enorme + i);
        }
        assertThat(limites.tentarLogin("10.0.3.0", enorme)).as("os 254 primeiros caracteres são a chave").isPresent();
        assertThat(limites.tentarLogin("10.0.4.1", null)).isEmpty();
    }

    @Test
    @DisplayName("variações do mesmo e-mail que o MySQL trata como iguais contam juntas")
    void variacoesDoEmail() {
        assertThat(LimitesDoPortal.chaveDoEmail(" Víctor@X.com\u00a0")).isEqualTo("victor@x.com");
        assertThat(LimitesDoPortal.chaveDoEmail("vi\u200Bctor@x.com")).isEqualTo("victor@x.com");
        assertThat(LimitesDoPortal.chaveDoEmail("ｖｉｃｔｏｒ@x.com")).isEqualTo("victor@x.com");

        String[] variacoes = {"victor@x.com", "víctor@x.com", "vìctor@x.com", "VICTOR@x.com", "victor@x.com\u00a0"};
        for (int i = 0; i < 5; i++) {
            assertThat(limites.tentarLogin("10.0.5." + i, variacoes[i])).isEmpty();
        }
        assertThat(limites.tentarLogin("10.0.5.0", "vîctor@x.com")).isPresent();
    }

    @Test
    @DisplayName("IPv6 conta pela rede /64; IPv4 e IPv4 escrito como IPv6 contam pelo endereço")
    void chaveDoIp() {
        assertThat(LimitesDoPortal.chaveDoIp("2001:db8:0:1:aaaa::1")).isEqualTo("2001:db8:0:1::/64");
        assertThat(LimitesDoPortal.chaveDoIp("2001:db8:0:1:bbbb::2")).isEqualTo("2001:db8:0:1::/64");
        assertThat(LimitesDoPortal.chaveDoIp("2001:db8:0:2::1")).isEqualTo("2001:db8:0:2::/64");
        assertThat(LimitesDoPortal.chaveDoIp("0:0:0:0:0:0:0:1")).isEqualTo("0:0:0:0::/64");
        assertThat(LimitesDoPortal.chaveDoIp("::ffff:10.0.0.1")).isEqualTo("10.0.0.1");
        assertThat(LimitesDoPortal.chaveDoIp("10.0.0.1")).isEqualTo("10.0.0.1");

        for (int i = 0; i < 3; i++) {
            limites.tentarLogin("2001:db8:0:9::" + (i + 1), "erro" + i + "@x.com");
        }
        assertThat(limites.tentarLogin("2001:db8:0:9::ffff", "outro@x.com")).as("mesma rede /64").isPresent();
    }

    @Test
    @DisplayName("cadastro: conta cada envio, menos os devolvidos por erro de digitação; ativação: só link inválido conta")
    void cadastroEAtivacao() {
        for (int i = 0; i < 5; i++) {
            assertThat(limites.tentarCadastro("1.1.1.1")).isEmpty();
            limites.cadastroComErroDeDigitacao("1.1.1.1");
        }
        assertThat(limites.tentarCadastro("1.1.1.1")).isEmpty();
        assertThat(limites.tentarCadastro("1.1.1.1")).isEmpty();
        assertThat(limites.tentarCadastro("1.1.1.1")).isPresent();

        for (int i = 0; i < 5; i++) {
            assertThat(limites.tentarAtivacao("1.1.1.1")).isEmpty();
            limites.ativacaoValida("1.1.1.1");
        }
        limites.tentarAtivacao("1.1.1.1");
        limites.tentarAtivacao("1.1.1.1");
        assertThat(limites.tentarAtivacao("1.1.1.1")).isPresent();
    }

    @Test
    @DisplayName("mensagem arredonda os minutos para cima, com singular e plural")
    void mensagem() {
        assertThat(LimitesDoPortal.mensagem(Duration.ofSeconds(1)))
                .isEqualTo("Muitas tentativas. Tente de novo em 1 minuto.");
        assertThat(LimitesDoPortal.mensagem(Duration.ofSeconds(61)))
                .isEqualTo("Muitas tentativas. Tente de novo em 2 minutos.");
        assertThat(LimitesDoPortal.mensagem(Duration.ofMinutes(15)))
                .isEqualTo("Muitas tentativas. Tente de novo em 15 minutos.");
    }

    @Test
    @DisplayName("configuração inválida impede a aplicação de subir, citando a propriedade")
    void configuracaoInvalida() {
        assertThatThrownBy(() -> new LimitesDoPortal("10/15m", "20/1h", "cinco", "20/15m"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("agendamento.limite.cadastro-ip");
    }
}
