package com.guilhermebraga.agendamento_api.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestHandler;
import org.springframework.security.web.csrf.DeferredCsrfToken;
import org.springframework.stereotype.Component;

/**
 * A sessão do portal mudou de dono (login, cadastro com entrada automática, ativação ou logout):
 * novo id de sessão e novo token CSRF.
 * <p>
 * O portal entra pelo controller, não pelo {@code formLogin}, então o {@code CsrfAuthenticationStrategy}
 * do Spring Security não roda. E o {@code changeSessionId()} mantém os atributos da sessão, inclusive
 * o token CSRF: sem esta troca, um formulário aberto antes do login continuaria valendo depois.
 * Aqui é feito o mesmo que aquela estratégia faz no painel, com o repositório e o tratamento de
 * token da cadeia web ({@code SecurityConfig}).
 */
@Component
public class TrocaDeDonoDaSessao {

    private final CsrfTokenRepository csrfTokenRepository;
    private final CsrfTokenRequestHandler csrfTokenRequestHandler;

    public TrocaDeDonoDaSessao(CsrfTokenRepository csrfTokenRepository,
                               CsrfTokenRequestHandler csrfTokenRequestHandler) {
        this.csrfTokenRepository = csrfTokenRepository;
        this.csrfTokenRequestHandler = csrfTokenRequestHandler;
    }

    /**
     * Troca o id da sessão e o token CSRF. Funciona também numa requisição que ainda não tem sessão:
     * ela é criada antes, porque o {@code changeSessionId()} exige uma sessão existente.
     */
    public void trocar(HttpServletRequest request, HttpServletResponse response) {
        // Sem sessão, o changeSessionId() lançaria IllegalStateException (erro 500)
        request.getSession();
        // Novo id de sessão: evita fixação de sessão
        request.changeSessionId();
        // O token de antes deixa de valer; o novo é criado e guardado na primeira vez que for usado
        csrfTokenRepository.saveToken(null, request, response);
        DeferredCsrfToken novo = csrfTokenRepository.loadDeferredToken(request, response);
        // Se esta mesma requisição renderizar uma página, ela já leva o token novo
        csrfTokenRequestHandler.handle(request, response, novo::get);
    }
}
