package com.guilhermebraga.agendamento_api.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Exceção lançada quando um recurso não é encontrado no banco.
 * Mapeada para HTTP 404 Not Found.
 *
 * @author Guilherme Braga
 */
@ResponseStatus(HttpStatus.NOT_FOUND) // telas (painel e portal): página 404 em vez de 500; a API usa o GlobalExceptionHandler
public class ResourceNotFoundException extends RuntimeException {

    public ResourceNotFoundException(String recurso, Long id) {
        super(recurso + " com ID " + id + " não encontrado(a).");
    }
}