package com.guilhermebraga.agendamento_api.security;

import com.guilhermebraga.agendamento_api.exception.CorpoDeErro;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.core.exc.JacksonIOException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 401 e 403 da cadeia de segurança da API ({@code /api/**}) no mesmo JSON de erro dos
 * controllers ({@link CorpoDeErro}), em vez de 401 sem corpo e 403 no formato do Spring.
 * <ul>
 *   <li>401 (sem token, token inválido, expirado ou de usuário que não existe mais): mensagem
 *       genérica, sem dizer qual foi o motivo nem repetir o token.</li>
 *   <li>403 (token válido sem o papel exigido, ex.: USER num {@code POST}).</li>
 * </ul>
 * Usado só no {@code apiFilterChain}; o painel e o portal continuam redirecionando para o login.
 *
 * @author Guilherme Braga
 */
@Component
@RequiredArgsConstructor
public class ErroJsonDaApi implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final JsonMapper jsonMapper;

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException ex) throws IOException {
        // RFC 6750: o 401 de uma API Bearer indica o esquema esperado
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        escrever(response, HttpStatus.UNAUTHORIZED, CorpoDeErro.MENSAGEM_NAO_AUTENTICADO);
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException ex) throws IOException {
        escrever(response, HttpStatus.FORBIDDEN, CorpoDeErro.MENSAGEM_ACESSO_NEGADO);
    }

    /**
     * Escreve o JSON de erro da API ({@link CorpoDeErro}) direto na resposta.
     * Também usado pelo {@code ErrosDeRotaDaApi} (404 de rota inexistente e 405 em {@code /api/**}).
     * Se a resposta já foi enviada, não faz nada. Falha de escrita (ex.: o cliente desconectou)
     * sai como {@link IOException}, que quem chama já trata.
     */
    public void escrever(HttpServletResponse response, HttpStatus status, String mensagem) throws IOException {
        if (response.isCommitted()) {
            return;
        }
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        try {
            jsonMapper.writeValue(response.getOutputStream(), CorpoDeErro.montar(status, mensagem, null));
        } catch (JacksonIOException e) {
            // O Jackson 3 embrulha a falha de I/O numa exceção não checada: devolve a original
            IOException causa = e.getCause();
            throw causa != null ? causa : new IOException(e);
        }
    }
}
