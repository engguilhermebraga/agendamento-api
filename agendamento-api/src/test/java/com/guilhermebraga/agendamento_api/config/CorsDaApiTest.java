package com.guilhermebraga.agendamento_api.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.DefaultCorsProcessor;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Leitura de {@code app.cors.allowed-origins} pelo {@link SecurityConfig}: lista separada por
 * vírgula, vazia = nenhuma origem externa, e nunca {@code *} (as credenciais ficam liberadas).
 */
@DisplayName("Configuração — origens do CORS da API")
class CorsDaApiTest {

    private static MockHttpServletResponse preflight(CorsConfigurationSource source, String origem) throws IOException {
        MockHttpServletRequest request = new MockHttpServletRequest("OPTIONS", "/api/v1/servicos");
        request.addHeader(HttpHeaders.ORIGIN, origem);
        request.addHeader(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET");
        MockHttpServletResponse response = new MockHttpServletResponse();
        new DefaultCorsProcessor().processRequest(source.getCorsConfiguration(request), request, response);
        return response;
    }

    @ParameterizedTest(name = "[{index}] \"{0}\"")
    @NullAndEmptySource
    @ValueSource(strings = {"   ", " , ,"})
    @DisplayName("vazia ou em branco: nenhuma origem liberada")
    void vaziaNaoLiberaNada(String valor) {
        assertThat(SecurityConfig.origensPermitidas(valor)).isEmpty();
    }

    @Test
    @DisplayName("lista separada por vírgula, sem espaços e sem itens vazios")
    void listaSeparadaPorVirgula() {
        assertThat(SecurityConfig.origensPermitidas(" http://localhost:3000 , https://app.exemplo.com.br,"))
                .containsExactly("http://localhost:3000", "https://app.exemplo.com.br");
    }

    @ParameterizedTest(name = "[{index}] \"{0}\"")
    @ValueSource(strings = {"*", "https://app.exemplo.com.br,*", "https://*.exemplo.com.br"})
    @DisplayName("curinga '*' é recusado com mensagem que cita a variável")
    void curingaERecusado(String valor) {
        assertThatThrownBy(() -> SecurityConfig.origensPermitidas(valor))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CORS_ALLOWED_ORIGINS")
                .hasMessageContaining("'*'");
    }

    @Test
    @DisplayName("sem origens (padrão do prod): preflight de qualquer site é recusado, sem Access-Control-Allow-Origin")
    void semOrigensRecusaTodoPreflight() throws IOException {
        CorsConfigurationSource source = new SecurityConfig().corsConfigurationSource("");

        MockHttpServletResponse response = preflight(source, "http://localhost:3000");

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isNull();
    }

    @Test
    @DisplayName("com origens: só as listadas recebem Access-Control-Allow-Origin, com credenciais")
    void comOrigensLiberaSoAsListadas() throws IOException {
        CorsConfigurationSource source = new SecurityConfig().corsConfigurationSource("https://app.exemplo.com.br");

        MockHttpServletResponse liberada = preflight(source, "https://app.exemplo.com.br");
        assertThat(liberada.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isEqualTo("https://app.exemplo.com.br");
        assertThat(liberada.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS)).isEqualTo("true");

        MockHttpServletResponse recusada = preflight(source, "https://outro.exemplo.com.br");
        assertThat(recusada.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isNull();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"/web/login", "/dashboard", "/portal/ativar", "/api-docs", "/apiv1/servicos"})
    @DisplayName("a configuração vale só para /api/**: fora da API não há CORS, nem se outra cadeia herdar o .cors()")
    void soParaAApi(String caminho) {
        CorsConfigurationSource source = new SecurityConfig().corsConfigurationSource("https://app.exemplo.com.br");

        assertThat(source.getCorsConfiguration(new MockHttpServletRequest("OPTIONS", caminho))).isNull();
        assertThat(source.getCorsConfiguration(new MockHttpServletRequest("OPTIONS", "/api/v1/servicos"))).isNotNull();
    }
}
