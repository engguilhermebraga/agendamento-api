package com.guilhermebraga.agendamento_api.controller.portal;

import org.springframework.test.web.servlet.MvcResult;

import java.io.UnsupportedEncodingException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Lê o token CSRF que o Thymeleaf põe no formulário da página, como o navegador enviaria.
 * Serve para testar o CSRF de verdade, sem o {@code csrf()} do spring-security-test.
 * <p>
 * O valor muda a cada página ({@code XorCsrfTokenRequestAttributeHandler}) mesmo com o token da
 * sessão igual: por isso os testes conferem se o envio é aceito ou recusado, não o texto.
 */
final class TokenCsrfDaPagina {

    private static final Pattern CAMPO_CSRF = Pattern.compile("<input[^>]*name=\"_csrf\"[^>]*value=\"([^\"]+)\"");

    private TokenCsrfDaPagina() {
    }

    static String de(MvcResult pagina) throws UnsupportedEncodingException {
        Matcher campo = CAMPO_CSRF.matcher(pagina.getResponse().getContentAsString());
        assertThat(campo.find()).as("a página tem um formulário com o campo _csrf").isTrue();
        return campo.group(1);
    }
}
