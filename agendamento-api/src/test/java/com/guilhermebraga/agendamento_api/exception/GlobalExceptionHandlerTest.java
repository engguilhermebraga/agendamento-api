package com.guilhermebraga.agendamento_api.exception;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;
import org.springframework.web.util.WebUtils;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("GlobalExceptionHandler — casos unitários")
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @SuppressWarnings("unused")
    private void metodoQualquer(Object corpo) {
        // só fornece um MethodParameter para a exceção
    }

    @Test
    @DisplayName("Mensagem nula vira texto padrão, erros do mesmo campo são juntados em ordem e erros da classe vão em 'geral'")
    @SuppressWarnings("unchecked")
    void validacaoCompleta() throws Exception {
        BeanPropertyBindingResult resultado = new BeanPropertyBindingResult(new Object(), "request");
        resultado.addError(new FieldError("request", "email", null, false, null, null, null));
        resultado.addError(new FieldError("request", "nome", "obrigatório"));
        resultado.addError(new FieldError("request", "nome", "curto demais"));
        resultado.addError(new ObjectError("request", "O fim deve ser depois do início."));
        MethodParameter parametro = new MethodParameter(
                getClass().getDeclaredMethod("metodoQualquer", Object.class), 0);

        ResponseEntity<Object> resposta = handler.handleMethodArgumentNotValid(
                new MethodArgumentNotValidException(parametro, resultado), new HttpHeaders(),
                HttpStatus.BAD_REQUEST, new ServletWebRequest(new MockHttpServletRequest()));

        assertThat(resposta.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        Map<String, Object> corpo = (Map<String, Object>) resposta.getBody();
        Map<String, String> detalhes = (Map<String, String>) corpo.get("detalhes");
        assertThat(detalhes)
                .containsEntry("email", GlobalExceptionHandler.MENSAGEM_VALOR_INVALIDO)
                .containsEntry("nome", "curto demais; obrigatório")
                .containsEntry(GlobalExceptionHandler.CHAVE_ERROS_GERAIS, "O fim deve ser depois do início.");
    }

    @Test
    @DisplayName("Resposta já enviada: não escreve um segundo corpo")
    void respostaJaEnviadaNaoEscreveCorpo() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.getWriter().write("[{\"id\":1}");
        response.flushBuffer();

        ResponseEntity<Object> resposta = handler.handleException(
                new AsyncRequestTimeoutException(),
                new ServletWebRequest(new MockHttpServletRequest(), response));

        assertThat(resposta).isNull();
    }

    @Test
    @DisplayName("5xx diferente de 500 mantém o status no corpo, traz referência e registra a exceção na requisição")
    @SuppressWarnings("unchecked")
    void erro503MantemStatus() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/agendamentos");
        AsyncRequestTimeoutException ex = new AsyncRequestTimeoutException();

        ResponseEntity<Object> resposta = handler.handleException(
                ex, new ServletWebRequest(request, new MockHttpServletResponse()));

        assertThat(resposta.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        Map<String, Object> corpo = (Map<String, Object>) resposta.getBody();
        assertThat(corpo).containsEntry("status", 503)
                .containsEntry("mensagem", GlobalExceptionHandler.MENSAGEM_ERRO_INTERNO)
                .containsKey("referencia");
        assertThat(request.getAttribute(WebUtils.ERROR_EXCEPTION_ATTRIBUTE)).isSameAs(ex);
    }
}
