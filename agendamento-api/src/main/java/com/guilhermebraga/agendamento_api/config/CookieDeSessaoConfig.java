package com.guilhermebraga.agendamento_api.config;

import org.springframework.boot.web.server.servlet.CookieSameSiteSupplier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Cookies do app com {@code SameSite=Lax}, em todos os perfis. Hoje o único cookie é o de sessão
 * ({@code JSESSIONID}), que continua {@code HttpOnly} (padrão do Spring Boot).
 * <p>
 * Com {@code Lax}, o navegador não manda o cookie em requisições de outro site que mudam dados
 * (POST de um formulário em outra página, imagem ou frame), uma segunda barreira além do token CSRF.
 * Não é {@code Strict} de propósito: com ele, quem abre um link do sistema vindo de outro site
 * (e-mail, WhatsApp) chega sem o cookie e aparece deslogado.
 * <p>
 * Fica no código, e não em {@code server.servlet.session.cookie.same-site}: é regra de segurança do
 * app, não configuração de cada instalação, e assim o teste com o servidor de verdade prova a regra
 * de produção (o {@code application.properties} dos testes substitui o principal).
 *
 * @author Guilherme Braga
 */
@Configuration
public class CookieDeSessaoConfig {

    @Bean
    public CookieSameSiteSupplier cookiesComSameSiteLax() {
        return CookieSameSiteSupplier.ofLax();
    }
}
