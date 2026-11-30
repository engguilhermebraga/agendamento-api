package com.guilhermebraga.agendamento_api.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("LinkDoPortal — endereço do link de ativação")
class LinkDoPortalTest {

    @AfterEach
    void limpar() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("com AGENDAMENTO_PORTAL_URL_BASE usa o endereço público configurado")
    void comUrlBase() {
        assertThat(new LinkDoPortal(" https://agenda.clinica.com.br/ ").ativacao("abc_-1"))
                .isEqualTo("https://agenda.clinica.com.br/portal/ativar?token=abc_-1");
    }

    @Test
    @DisplayName("endereço sem http:// ou https:// impede a aplicação de subir (o link sairia quebrado)")
    void urlBaseInvalida() {
        assertThatThrownBy(() -> new LinkDoPortal("agenda.clinica.com.br"))
                .hasMessageContaining("https://");
        assertThatThrownBy(() -> new LinkDoPortal("ftp://agenda.clinica.com.br"))
                .hasMessageContaining("url-base");
        assertThat(new LinkDoPortal("http://localhost:8081/app").ativacao("x"))
                .isEqualTo("http://localhost:8081/app/portal/ativar?token=x");
    }

    @Test
    @DisplayName("sem ela usa o endereço da requisição atual")
    void semUrlBase() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setServerName("localhost");
        request.setServerPort(8081);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        assertThat(new LinkDoPortal("").ativacao("abc")).isEqualTo("http://localhost:8081/portal/ativar?token=abc");
    }
}
