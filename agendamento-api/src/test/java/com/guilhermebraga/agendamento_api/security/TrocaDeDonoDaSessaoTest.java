package com.guilhermebraga.agendamento_api.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("TrocaDeDonoDaSessao — novo id de sessão e novo token CSRF")
class TrocaDeDonoDaSessaoTest {

    private final HttpSessionCsrfTokenRepository repositorio = new HttpSessionCsrfTokenRepository();
    private final TrocaDeDonoDaSessao troca =
            new TrocaDeDonoDaSessao(repositorio, new XorCsrfTokenRequestAttributeHandler());

    private final MockHttpServletRequest request = new MockHttpServletRequest("POST", "/portal/login");
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    /** O token que a página renderizada nesta requisição receberia (gerado e guardado ao ser lido). */
    private CsrfToken tokenDaRequisicao() {
        return (CsrfToken) request.getAttribute(CsrfToken.class.getName());
    }

    @Test
    @DisplayName("requisição ainda sem sessão: cria a sessão em vez de erro 500, e a página recebe um token")
    void semSessao() {
        assertThat(request.getSession(false)).isNull();

        troca.trocar(request, response);

        assertThat(request.getSession(false)).as("a sessão foi criada").isNotNull();
        assertThat(tokenDaRequisicao()).isNotNull();
        assertThat(tokenDaRequisicao().getToken()).isNotBlank();
        assertThat(repositorio.loadToken(request)).as("o token novo ficou guardado na sessão").isNotNull();
    }

    @Test
    @DisplayName("sessão com token: troca o id da sessão e o token guardado nela")
    void comSessaoETokenAnterior() {
        String idAntes = request.getSession(true).getId();
        CsrfToken antes = repositorio.generateToken(request);
        repositorio.saveToken(antes, request, response);

        troca.trocar(request, response);
        tokenDaRequisicao().getToken(); // a página lê o token: o novo é gerado e guardado

        assertThat(request.getSession(false).getId()).as("novo id de sessão").isNotEqualTo(idAntes);
        CsrfToken guardado = repositorio.loadToken(request);
        assertThat(guardado).isNotNull();
        assertThat(guardado.getToken()).as("o token de antes deixou de valer").isNotEqualTo(antes.getToken());
    }
}
