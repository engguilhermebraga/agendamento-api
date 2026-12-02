package com.guilhermebraga.agendamento_api.exception;

import com.guilhermebraga.agendamento_api.security.ErroJsonDaApi;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

@DisplayName("ErrosDeRotaDaApi — falha ao escrever o JSON de erro")
class ErrosDeRotaDaApiTest {

    @Test
    @DisplayName("cliente desconectou no meio da escrita: o erro conta como tratado, sem passar ao tratamento padrão")
    void falhaAoEscreverNaoPassaAoTratamentoPadrao() throws Exception {
        ErroJsonDaApi erroJson = mock(ErroJsonDaApi.class);
        doThrow(new IOException("Broken pipe")).when(erroJson).escrever(any(), any(), any());
        ErrosDeRotaDaApi resolvedor = new ErrosDeRotaDaApi(erroJson);

        ModelAndView resultado = resolvedor.resolveException(
                new MockHttpServletRequest("GET", "/api/v1/inexistente"), new MockHttpServletResponse(), null,
                new NoResourceFoundException(HttpMethod.GET, "/api/v1/inexistente", "api/v1/inexistente"));

        // null passaria a requisição aos resolvedores padrão, que tentariam um sendError numa
        // resposta já comprometida e encheriam o log com mais erros para um único 404
        assertThat(resultado).isNotNull();
        assertThat(resultado.isEmpty()).isTrue();
    }
}
