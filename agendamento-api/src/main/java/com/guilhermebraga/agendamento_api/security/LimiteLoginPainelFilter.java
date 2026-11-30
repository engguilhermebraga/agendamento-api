package com.guilhermebraga.agendamento_api.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.Optional;

/**
 * Limite de tentativas no login do painel. Roda na cadeia web logo antes do filtro de login do
 * Spring Security (e depois do CSRF): no {@code POST /web/login}, conta a tentativa antes de
 * conferir a senha. Bloqueado, a tela de login volta com o aviso, status 429 e {@code Retry-After},
 * sem chegar a conferir a senha.
 * <p>
 * Não é um {@code @Component} de propósito: assim o Spring Boot não o registra também como filtro
 * global do servlet. O acerto é devolvido por {@link #aoEntrar}.
 */
public class LimiteLoginPainelFilter extends OncePerRequestFilter {

    /** Atributo da requisição com o aviso de bloqueio, lido pela tela de login. */
    public static final String ATRIBUTO_MENSAGEM = "mensagemBloqueio";
    static final String PARAMETRO_USUARIO = "username";

    private final LimitesDoPainel limites;
    private final String urlLogin;
    /**
     * O mesmo critério do filtro de login do Spring Security (caminho já decodificado): comparar o
     * URI cru deixaria passar sem contar um {@code POST /web/%6Cogin}, que o login aceita.
     */
    private final RequestMatcher postDoLogin;

    public LimiteLoginPainelFilter(LimitesDoPainel limites, String urlLogin) {
        this.limites = limites;
        this.urlLogin = urlLogin;
        this.postDoLogin = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, urlLogin);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !postDoLogin.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Optional<Duration> espera = limites.tentarLogin(request.getRemoteAddr(), request.getParameter(PARAMETRO_USUARIO));
        if (espera.isEmpty()) {
            chain.doFilter(request, response);
            return;
        }
        LimiteDeLogin.marcarMuitasTentativas(response, espera.get());
        request.setAttribute(ATRIBUTO_MENSAGEM, LimiteDeLogin.mensagem(espera.get()));
        // Mostra a própria tela de login (GET), sem redirecionar: o status 429 chega ao navegador
        request.getRequestDispatcher(urlLogin).forward(new HttpServletRequestWrapper(request) {
            @Override
            public String getMethod() {
                return "GET";
            }
        }, response);
    }

    /**
     * Sucesso do login do painel: devolve a tentativa e zera o contador do usuário, depois segue
     * sempre para {@code destino} (como o antigo {@code defaultSuccessUrl(destino, true)}).
     */
    public static AuthenticationSuccessHandler aoEntrar(LimitesDoPainel limites, String destino) {
        SimpleUrlAuthenticationSuccessHandler painel = new SimpleUrlAuthenticationSuccessHandler(destino);
        painel.setAlwaysUseDefaultTargetUrl(true);
        return (HttpServletRequest request, HttpServletResponse response, Authentication autenticacao) -> {
            limites.loginAceito(request.getRemoteAddr(), request.getParameter(PARAMETRO_USUARIO));
            painel.onAuthenticationSuccess(request, response, autenticacao);
        };
    }
}
