package com.guilhermebraga.agendamento_api.exception;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Formato único das respostas de erro da API ({@code timestamp}, {@code status}, {@code erro},
 * {@code mensagem} e, quando houver, {@code detalhes}).
 * <p>
 * Usado pelo {@link GlobalExceptionHandler} (erros dentro dos controllers), pelo
 * {@code ErroJsonDaApi} (401 e 403 da camada de segurança, antes de chegar a um controller)
 * e pelo {@link ErrosDeRotaDaApi} (404 de rota inexistente e 405 de método não mapeado),
 * para que o cliente da API receba sempre a mesma estrutura.
 *
 * @author Guilherme Braga
 */
public final class CorpoDeErro {

    /** 401 da segurança: genérica, sem dizer se o token faltou, é inválido ou expirou. */
    public static final String MENSAGEM_NAO_AUTENTICADO =
            "Autenticação necessária. Envie um token válido no cabeçalho Authorization.";
    public static final String MENSAGEM_ACESSO_NEGADO = "Acesso negado.";
    /** 404 sem mensagem própria (ex.: rota inexistente): não repete o caminho pedido. */
    public static final String MENSAGEM_NAO_ENCONTRADO = "Recurso não encontrado.";
    /** 405: os métodos aceitos vão no cabeçalho {@code Allow}, não no corpo. */
    public static final String MENSAGEM_METODO_NAO_PERMITIDO = "Método HTTP não permitido para este recurso.";

    private CorpoDeErro() {
    }

    /**
     * Monta o corpo padronizado de uma resposta de erro.
     * O mapa devolvido é mutável, para quem precisar acrescentar um campo (ex.: {@code referencia} no 500).
     */
    public static Map<String, Object> montar(HttpStatus status, String mensagem, @Nullable Object detalhes) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", LocalDateTime.now().toString());
        body.put("status", status.value());
        body.put("erro", status.getReasonPhrase());
        body.put("mensagem", mensagem);
        if (detalhes != null) {
            body.put("detalhes", detalhes);
        }
        return body;
    }
}
