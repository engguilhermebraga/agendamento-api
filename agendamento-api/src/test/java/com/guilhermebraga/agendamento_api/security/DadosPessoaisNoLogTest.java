package com.guilhermebraga.agendamento_api.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("DadosPessoaisNoLog — CPF e e-mail mascarados para o log")
class DadosPessoaisNoLogTest {

    @Nested
    @DisplayName("CPF")
    class Cpf {

        @Test
        @DisplayName("deixa só os 2 últimos dígitos e não quebra com valor curto ou nulo")
        void soOsDoisUltimosDigitos() {
            assertThat(DadosPessoaisNoLog.cpf("12345678900")).isEqualTo("*********00");
            assertThat(DadosPessoaisNoLog.cpf("123")).isEqualTo("*23");
            assertThat(DadosPessoaisNoLog.cpf("12")).isEqualTo("***");
            assertThat(DadosPessoaisNoLog.cpf("")).isEqualTo("***");
            assertThat(DadosPessoaisNoLog.cpf(null)).isEqualTo("***");
        }

        @Test
        @DisplayName("quebra de linha no fim vira ? (não forja linha no log)")
        void semQuebraDeLinha() {
            assertThat(DadosPessoaisNoLog.cpf("123456789\r\n")).isEqualTo("*********??");
        }
    }

    @Nested
    @DisplayName("E-mail")
    class Email {

        @ParameterizedTest(name = "{0} → {1}")
        @CsvSource(delimiter = '|', textBlock = """
                maria.silva@teste.com     | m***@teste.com
                ab@x.com.br               | a***@x.com.br
                a@teste.com               | ***@teste.com
                @teste.com                | ***@teste.com
                a@b@teste.com             | a***@teste.com
                MARIA@Teste.COM           | M***@Teste.COM
                😀x@teste.com             | 😀***@teste.com
                😀@teste.com              | ***@teste.com
                """)
        @DisplayName("primeira letra (só se houver mais de uma antes do @) e o domínio")
        void primeiraLetraEDominio(String email, String esperado) {
            assertThat(DadosPessoaisNoLog.email(email)).isEqualTo(esperado);
        }

        @Test
        @DisplayName("nulo, vazio ou sem @ não mostra nada")
        void semArroba() {
            assertThat(DadosPessoaisNoLog.email(null)).isEqualTo("***");
            assertThat(DadosPessoaisNoLog.email("")).isEqualTo("***");
            assertThat(DadosPessoaisNoLog.email("maria.silva")).isEqualTo("***");
        }

        @Test
        @DisplayName("a parte antes do @ nunca aparece além da primeira letra")
        void naoMostraOUsuario() {
            assertThat(DadosPessoaisNoLog.email("maria.silva.costa@teste.com"))
                    .doesNotContain("maria").doesNotContain("silva").doesNotContain("costa");
        }

        @Test
        @DisplayName("separadores de linha do Unicode e inversão de direção do texto viram ?")
        void semSeparadoresDoUnicode() {
            // U+0085 (próxima linha), U+2028 e U+2029 (separadores): o @Email aceita, e há leitor de log que quebra a linha
            assertThat(DadosPessoaisNoLog.email("\u0085x@teste.com")).isEqualTo("?***@teste.com");
            assertThat(DadosPessoaisNoLog.email("\u2028x@teste.com")).isEqualTo("?***@teste.com");
            assertThat(DadosPessoaisNoLog.email("\u2029x@teste.com")).isEqualTo("?***@teste.com");
            // U+202E inverte a direção do texto que vem depois (disfarça o que aparece na tela)
            assertThat(DadosPessoaisNoLog.email("\u202Ex@teste.com")).isEqualTo("?***@teste.com");
            assertThat(DadosPessoaisNoLog.cpf("123456789\u2028\u0085")).isEqualTo("*********??");
        }

        @Test
        @DisplayName("quebra de linha e tab viram ? (não forjam linha no log)")
        void semCaracteresDeControle() {
            assertThat(DadosPessoaisNoLog.email("\nab@teste.com\r\n2026-12-02 INFO falso\t"))
                    .isEqualTo("?***@teste.com??2026-12-02 INFO falso?")
                    .doesNotContain("\n").doesNotContain("\r").doesNotContain("\t");
        }
    }
}
