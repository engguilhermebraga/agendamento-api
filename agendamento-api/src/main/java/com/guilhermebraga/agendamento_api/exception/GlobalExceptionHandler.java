package com.guilhermebraga.agendamento_api.exception;

import com.guilhermebraga.agendamento_api.controller.AgendamentoController;
import com.guilhermebraga.agendamento_api.controller.AuthController;
import com.guilhermebraga.agendamento_api.controller.ClienteController;
import com.guilhermebraga.agendamento_api.controller.ProfissionalController;
import com.guilhermebraga.agendamento_api.controller.ServicoController;
import com.guilhermebraga.agendamento_api.security.LimiteDeLogin;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.util.WebUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Intercepta e trata exceções lançadas APENAS nos controllers REST da API.
 * <p>
 * O escopo é restrito via assignableTypes para evitar que o handler
 * interfira no H2 Console, Swagger UI e outros servlets internos do Spring.
 * Por isso, erros que acontecem antes de existir um controller (rota inexistente → 404,
 * método não mapeado → 405) e os 401/403 da camada de segurança não passam por aqui.
 * <p>
 * Estende {@link ResponseEntityExceptionHandler} para que os erros do próprio Spring MVC
 * dentro desses controllers (JSON inválido, parâmetro com tipo errado ou ausente, tipo de
 * conteúdo não suportado) recebam o status certo (400, 415...) em vez de 500.
 * <p>
 * Nenhuma resposta repete a mensagem interna da exceção (SQL, classes, stack trace).
 * Num erro inesperado (5xx), a exceção completa vai para o log com um código de
 * referência, e a resposta traz só esse código.
 *
 * @author Guilherme Braga
 */
@RestControllerAdvice(assignableTypes = {
        AgendamentoController.class,
        AuthController.class,
        ClienteController.class,
        ProfissionalController.class,
        ServicoController.class
})
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    static final String MENSAGEM_ERRO_INTERNO = "Erro interno no servidor. Informe o código de referência ao suporte.";
    static final String MENSAGEM_VALOR_INVALIDO = "valor inválido";
    static final String MENSAGEM_INTEGRIDADE =
            "A operação conflita com dados existentes (registro duplicado ou em uso por outro cadastro).";
    static final String MENSAGEM_LOGIN_RECUSADO = "Usuário ou senha inválidos.";
    /** Chave de {@code detalhes} para erros de validação que não são de um campo (regras da classe). */
    static final String CHAVE_ERROS_GERAIS = "geral";

    /**
     * Trata erros de validação do @Valid — retorna 400 com as mensagens por campo.
     * Um campo com mais de um erro tem as mensagens juntas, em ordem alfabética, separadas por "; ".
     * Erros da classe inteira (sem campo) ficam em {@code detalhes.geral}.
     */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {

        // O validador devolve as violações sem ordem definida; ordenar deixa a resposta estável
        Map<String, List<String>> porCampo = new TreeMap<>();
        for (FieldError erro : ex.getBindingResult().getFieldErrors()) {
            porCampo.computeIfAbsent(erro.getField(), campo -> new ArrayList<>()).add(mensagem(erro));
        }
        for (ObjectError erro : ex.getBindingResult().getGlobalErrors()) {
            porCampo.computeIfAbsent(CHAVE_ERROS_GERAIS, campo -> new ArrayList<>()).add(mensagem(erro));
        }

        Map<String, String> erros = new LinkedHashMap<>();
        porCampo.forEach((campo, mensagens) ->
                erros.put(campo, String.join("; ", mensagens.stream().sorted().distinct().toList())));

        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .headers(headers)
                .body(buildBody(HttpStatus.BAD_REQUEST, "Erro de validação", erros));
    }

    private static String mensagem(ObjectError erro) {
        return erro.getDefaultMessage() != null ? erro.getDefaultMessage() : MENSAGEM_VALOR_INVALIDO;
    }

    /**
     * Trata recurso não encontrado — retorna 404.
     */
    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(
            ResourceNotFoundException ex) {

        return ResponseEntity
                .status(HttpStatus.NOT_FOUND)
                .body(buildBody(HttpStatus.NOT_FOUND, ex.getMessage(), null));
    }

    /**
     * Trata violação de regra de negócio — retorna 409.
     */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Map<String, Object>> handleBusinessException(
            BusinessException ex) {

        return ResponseEntity
                .status(HttpStatus.CONFLICT)
                .body(buildBody(HttpStatus.CONFLICT, ex.getMessage(), null));
    }

    /**
     * Login recusado (usuário inexistente, senha errada, conta bloqueada) — retorna 401
     * sempre com a mesma mensagem, para não revelar qual foi o motivo.
     */
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<Map<String, Object>> handleAuthentication(AuthenticationException ex) {
        return ResponseEntity
                .status(HttpStatus.UNAUTHORIZED)
                .body(buildBody(HttpStatus.UNAUTHORIZED, MENSAGEM_LOGIN_RECUSADO, null));
    }

    /**
     * Login bloqueado por excesso de tentativas — retorna 429 com o cabeçalho Retry-After (segundos).
     */
    @ExceptionHandler(MuitasTentativasException.class)
    public ResponseEntity<Map<String, Object>> handleMuitasTentativas(MuitasTentativasException ex) {
        return ResponseEntity
                .status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, LimiteDeLogin.retryAfter(ex.getEspera()))
                .body(buildBody(HttpStatus.TOO_MANY_REQUESTS, LimiteDeLogin.mensagem(ex.getEspera()), null));
    }

    /**
     * Acesso negado lançado dentro de um controller — retorna 403 (sem isto, cairia no 500).
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> handleAccessDenied(AccessDeniedException ex) {
        return ResponseEntity
                .status(HttpStatus.FORBIDDEN)
                .body(buildBody(HttpStatus.FORBIDDEN, "Acesso negado.", null));
    }

    /**
     * Trata violação de restrição do banco (único, chave estrangeira) — retorna 409
     * com mensagem genérica, sem o SQL. A mensagem do banco costuma trazer o valor
     * duplicado (e-mail, CPF), por isso só vai para o log em DEBUG.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, Object>> handleDataIntegrity(
            DataIntegrityViolationException ex, HttpServletRequest request) {

        log.warn("Violação de integridade em {} {} ({})", request.getMethod(), request.getRequestURI(),
                ex.getMostSpecificCause().getClass().getSimpleName());
        log.debug("Detalhe da violação de integridade", ex);
        return ResponseEntity
                .status(HttpStatus.CONFLICT)
                .body(buildBody(HttpStatus.CONFLICT, MENSAGEM_INTEGRIDADE, null));
    }

    /**
     * Captura qualquer exceção não tratada nos controllers REST — retorna 500.
     * A exceção vai para o log; a resposta só traz o código de referência.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleGenericException(
            Exception ex, HttpServletRequest request) {

        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(erroInterno(ex, HttpStatus.INTERNAL_SERVER_ERROR, request));
    }

    /**
     * Ponto único por onde passam as exceções do Spring MVC tratadas pela classe-base.
     * Troca o corpo padrão (ProblemDetail, que pode repetir a mensagem interna) pelo
     * formato da API, com mensagem genérica.
     */
    @Override
    protected @Nullable ResponseEntity<Object> handleExceptionInternal(
            Exception ex, @Nullable Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request) {

        HttpServletRequest servletRequest = null;
        if (request instanceof NativeWebRequest nativo) {
            HttpServletResponse response = nativo.getNativeResponse(HttpServletResponse.class);
            if (response != null && response.isCommitted()) {
                // Parte da resposta já foi enviada: não dá para escrever outro corpo (mesma regra da classe-base)
                log.warn("Resposta já enviada; erro não pode ser escrito: {}", ex.getClass().getSimpleName());
                return null;
            }
            servletRequest = nativo.getNativeRequest(HttpServletRequest.class);
        }

        HttpStatus status = HttpStatus.resolve(statusCode.value());
        if (status == null) {
            status = statusCode.is4xxClientError() ? HttpStatus.BAD_REQUEST : HttpStatus.INTERNAL_SERVER_ERROR;
        }

        Map<String, Object> corpo = status.is5xxServerError()
                ? erroInterno(ex, status, servletRequest)
                : buildBody(status, mensagemCliente(ex, status), null);
        return new ResponseEntity<>(corpo, headers, status);
    }

    /** Mensagem para erros do cliente (4xx) feita só com dados nossos, nunca com o texto da exceção. */
    private static String mensagemCliente(Exception ex, HttpStatus status) {
        if (ex instanceof HttpMessageNotReadableException) {
            return "Corpo da requisição ausente ou com JSON inválido.";
        }
        if (ex instanceof MethodArgumentTypeMismatchException mismatch) {
            return "Parâmetro '" + mismatch.getName() + "' com valor inválido.";
        }
        if (ex instanceof TypeMismatchException mismatch && mismatch.getPropertyName() != null) {
            return "Parâmetro '" + mismatch.getPropertyName() + "' com valor inválido.";
        }
        if (ex instanceof MissingServletRequestParameterException ausente) {
            return "Parâmetro obrigatório '" + ausente.getParameterName() + "' ausente.";
        }
        if (ex instanceof HttpMediaTypeNotSupportedException) {
            return "Tipo de conteúdo não suportado. Use application/json.";
        }
        return switch (status) {
            case BAD_REQUEST -> "Requisição inválida.";
            case NOT_FOUND -> "Recurso não encontrado.";
            case NOT_ACCEPTABLE -> "Formato de resposta não suportado.";
            default -> status.getReasonPhrase();
        };
    }

    /**
     * Loga a exceção com um código de referência e monta a resposta 5xx sem detalhes internos.
     * Também registra a exceção no atributo da requisição usado pelas métricas do Spring.
     */
    private Map<String, Object> erroInterno(Exception ex, HttpStatus status, @Nullable HttpServletRequest request) {
        String referencia = UUID.randomUUID().toString();
        String metodo = request != null ? request.getMethod() : "?";
        String uri = request != null ? request.getRequestURI() : "?";
        log.error("Erro inesperado em {} {} (referência {})", metodo, uri, referencia, ex);
        if (request != null) {
            request.setAttribute(WebUtils.ERROR_EXCEPTION_ATTRIBUTE, ex);
        }
        Map<String, Object> body = buildBody(status, MENSAGEM_ERRO_INTERNO, null);
        body.put("referencia", referencia);
        return body;
    }

    /**
     * Monta o corpo padronizado de todas as respostas de erro.
     */
    private static Map<String, Object> buildBody(HttpStatus status,
                                                 String message,
                                                 @Nullable Object detalhes) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", LocalDateTime.now().toString());
        body.put("status", status.value());
        body.put("erro", status.getReasonPhrase());
        body.put("mensagem", message);
        if (detalhes != null) {
            body.put("detalhes", detalhes);
        }
        return body;
    }
}
