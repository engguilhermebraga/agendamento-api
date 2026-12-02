package com.guilhermebraga.agendamento_api.exception;

import com.guilhermebraga.agendamento_api.security.ErroJsonDaApi;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.util.UrlPathHelper;

import java.io.IOException;

/**
 * 404 de rota inexistente e 405 de método não mapeado em {@code /api/**} no JSON de erro da API
 * ({@link CorpoDeErro}).
 * <p>
 * Esses erros acontecem antes de existir um controller (o Spring MVC não acha quem atenda a
 * requisição), por isso não passam pelo {@link GlobalExceptionHandler}, que continua com o escopo
 * restrito aos controllers da API. Sem esta classe, sairiam no formato padrão do Spring Boot
 * ({@code timestamp}, {@code status}, {@code error}, {@code path}).
 * <ul>
 *   <li>Só age em {@code /api/**}. No painel, no portal, no Swagger UI ({@code /api-docs}
 *       não é {@code /api/}) e no console H2, o tratamento continua o do Spring (página de erro).</li>
 *   <li>Só age quando nenhum controller foi escolhido: o que um controller lança continua
 *       com o {@link GlobalExceptionHandler}.</li>
 *   <li>Mensagem genérica, sem repetir o caminho pedido. O 405 mantém o cabeçalho {@code Allow}
 *       com os métodos aceitos.</li>
 * </ul>
 * A segurança roda antes, nos filtros: rota inexistente sem token continua 401 e, com token
 * {@code USER} num método de escrita, 403. Assim a API não revela quais rotas existem a quem
 * não está autenticado. A exceção é a parte pública {@code /api/v1/auth/**}, aberta a todos:
 * ali o 404 e o 405 saem mesmo sem token.
 * <p>
 * Ordem {@value #ORDEM}: antes do conjunto padrão de resolvedores do Spring MVC (ordem 0),
 * que responderia com {@code sendError} e levaria a requisição para a página {@code /error}.
 *
 * @author Guilherme Braga
 */
@Component
@RequiredArgsConstructor
public class ErrosDeRotaDaApi implements HandlerExceptionResolver, Ordered {

    static final int ORDEM = -1;

    private static final Logger log = LoggerFactory.getLogger(ErrosDeRotaDaApi.class);

    private final ErroJsonDaApi erroJsonDaApi;

    @Override
    public @Nullable ModelAndView resolveException(HttpServletRequest request, HttpServletResponse response,
                                                   @Nullable Object handler, Exception ex) {
        if (handler instanceof HandlerMethod || !naApi(request)) {
            return null;
        }

        HttpStatus status;
        String mensagem;
        if (ex instanceof NoResourceFoundException || ex instanceof NoHandlerFoundException) {
            status = HttpStatus.NOT_FOUND;
            mensagem = CorpoDeErro.MENSAGEM_NAO_ENCONTRADO;
        } else if (ex instanceof HttpRequestMethodNotSupportedException metodo) {
            status = HttpStatus.METHOD_NOT_ALLOWED;
            mensagem = CorpoDeErro.MENSAGEM_METODO_NAO_PERMITIDO;
            String permitidos = metodo.getHeaders().getFirst(HttpHeaders.ALLOW);
            if (permitidos != null) {
                response.setHeader(HttpHeaders.ALLOW, permitidos);
            }
        } else {
            return null;
        }

        try {
            erroJsonDaApi.escrever(response, status, mensagem);
        } catch (IOException e) {
            // Cliente desconectou no meio da escrita: desiste sem passar ao tratamento padrão, que
            // tentaria um sendError numa resposta já comprometida e só geraria mais erros no log
            log.warn("Falha ao escrever o erro {} da API: {}", status.value(), e.getClass().getSimpleName());
        }
        // ModelAndView vazio: erro tratado (a resposta já foi escrita, ou o cliente já foi embora)
        return new ModelAndView();
    }

    /**
     * Mesmo critério do {@code securityMatcher("/api/**")} da cadeia de segurança da API, com o
     * caminho decodificado como a segurança e o Spring MVC comparam ({@code /%61pi/...} é {@code /api/...}).
     */
    private static boolean naApi(HttpServletRequest request) {
        String caminho = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
        return caminho.equals("/api") || caminho.startsWith("/api/");
    }

    @Override
    public int getOrder() {
        return ORDEM;
    }
}
