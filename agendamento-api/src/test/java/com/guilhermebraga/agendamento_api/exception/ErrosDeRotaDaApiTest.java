package com.guilhermebraga.agendamento_api.exception;

import com.guilhermebraga.agendamento_api.security.ErroJsonDaApi;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Cliente que desconecta enquanto o JSON de erro é escrito, com o {@link ErroJsonDaApi} e o
 * Jackson de verdade: a resposta falha na escrita como o Tomcat falharia (broken pipe).
 */
@DisplayName("ErrosDeRotaDaApi — cliente desconectou durante a escrita do JSON de erro")
class ErrosDeRotaDaApiTest {

    private final ErroJsonDaApi erroJson = new ErroJsonDaApi(JsonMapper.builder().build());

    /** Resposta cuja conexão caiu: qualquer escrita no corpo falha com IOException. */
    private static final class RespostaComConexaoCaida extends MockHttpServletResponse {
        @Override
        public ServletOutputStream getOutputStream() {
            return new ServletOutputStream() {
                @Override
                public void write(int b) throws IOException {
                    throw new IOException("Broken pipe");
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setWriteListener(WriteListener listener) {
                }
            };
        }
    }

    @Test
    @DisplayName("a falha de escrita sai como IOException, não como exceção não checada do Jackson 3")
    void falhaDeEscritaSaiComoIOException() {
        assertThatThrownBy(() -> erroJson.escrever(new RespostaComConexaoCaida(), HttpStatus.NOT_FOUND, "x"))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Broken pipe");
    }

    @Test
    @DisplayName("404 da API com a conexão caída: o erro conta como tratado, sem escapar do resolvedor")
    void conexaoCaidaNoMeioDo404() {
        ErrosDeRotaDaApi resolvedor = new ErrosDeRotaDaApi(erroJson);

        ModelAndView resultado = resolvedor.resolveException(
                new MockHttpServletRequest("GET", "/api/v1/inexistente"), new RespostaComConexaoCaida(), null,
                new NoResourceFoundException(HttpMethod.GET, "/api/v1/inexistente", "api/v1/inexistente"));

        // Exceção escapando ou null levariam o Spring a outro tratamento numa resposta já
        // comprometida, com mais erros no log para um único 404
        assertThat(resultado).isNotNull();
        assertThat(resultado.isEmpty()).isTrue();
    }
}
