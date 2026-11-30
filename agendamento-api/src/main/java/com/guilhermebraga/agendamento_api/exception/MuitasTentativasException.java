package com.guilhermebraga.agendamento_api.exception;

import java.time.Duration;

/**
 * Login recusado por excesso de tentativas, antes de conferir a senha. Vira 429 com
 * {@code Retry-After} no {@link GlobalExceptionHandler}.
 */
public class MuitasTentativasException extends RuntimeException {

    private final transient Duration espera;

    public MuitasTentativasException(Duration espera) {
        super("Muitas tentativas");
        this.espera = espera;
    }

    public Duration getEspera() {
        return espera;
    }
}
