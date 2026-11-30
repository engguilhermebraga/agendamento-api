package com.guilhermebraga.agendamento_api.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Monta o link de ativação que a clínica envia ao cliente.
 * O endereço público vem de {@code agendamento.portal.url-base} ({@code AGENDAMENTO_PORTAL_URL_BASE},
 * ex.: {@code https://agenda.clinica.com.br}). Sem ele, usa o endereço da própria requisição,
 * o que basta quando a aplicação é acessada direto, sem proxy na frente.
 */
@Component
public class LinkDoPortal {

    private final String urlBase;

    public LinkDoPortal(@Value("${agendamento.portal.url-base:}") String urlBase) {
        this.urlBase = urlBase == null ? "" : urlBase.trim().replaceAll("/+$", "");
        if (!this.urlBase.isEmpty() && !this.urlBase.matches("(?i)https?://[^/\\s]+(/\\S*)?")) {
            throw new IllegalStateException("agendamento.portal.url-base (\"" + this.urlBase
                    + "\") precisa ser um endereço completo, com http:// ou https:// (ex.: https://agenda.clinica.com.br).");
        }
    }

    public String ativacao(String codigo) {
        UriComponentsBuilder base = urlBase.isEmpty()
                ? ServletUriComponentsBuilder.fromCurrentContextPath()
                : UriComponentsBuilder.fromUriString(urlBase);
        return base.path("/portal/ativar").queryParam("token", codigo).build().toUriString();
    }
}
