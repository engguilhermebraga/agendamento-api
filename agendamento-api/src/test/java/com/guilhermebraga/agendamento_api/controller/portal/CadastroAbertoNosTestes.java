package com.guilhermebraga.agendamento_api.controller.portal;

import com.guilhermebraga.agendamento_api.config.ArmadilhaDeRobosConfig;
import com.guilhermebraga.agendamento_api.security.ArmadilhaDeRobos;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Duration;
import java.time.Instant;

/**
 * Para os testes que enviam o cadastro do portal: a sessão da requisição fica com o formulário
 * aberto há 1 minuto, como uma pessoa que abriu a página e preencheu (proteção contra robôs,
 * {@link ArmadilhaDeRobos}). Use junto com {@code .session(...)}, se o teste tiver a própria sessão.
 */
public final class CadastroAbertoNosTestes {

    private CadastroAbertoNosTestes() {
    }

    public static RequestPostProcessor cadastroAberto() {
        return requisicao -> {
            requisicao.getSession().setAttribute(
                    ArmadilhaDeRobos.atributoDaSessao(ArmadilhaDeRobosConfig.CADASTRO_DO_PORTAL),
                    Instant.now().minus(Duration.ofMinutes(1)));
            return requisicao;
        };
    }
}
