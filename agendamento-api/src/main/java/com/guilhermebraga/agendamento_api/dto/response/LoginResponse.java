package com.guilhermebraga.agendamento_api.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LoginResponse {

    private String token;
    private String tipo;

    /**
     * Instante em que o token expira, igual ao claim {@code exp}. Sai no JSON em ISO-8601 UTC
     * (ex.: {@code 2026-12-02T22:05:40Z}), sem depender do fuso do servidor.
     */
    private Instant expiracao;
}
