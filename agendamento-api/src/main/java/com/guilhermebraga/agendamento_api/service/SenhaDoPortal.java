package com.guilhermebraga.agendamento_api.service;

import com.guilhermebraga.agendamento_api.exception.BusinessException;

import java.nio.charset.StandardCharsets;

/**
 * Regras da senha do cliente no portal, iguais no cadastro e na ativação pelo link da clínica.
 */
public final class SenhaDoPortal {

    public static final int MINIMO = 6;
    /** O BCrypt só usa os primeiros 72 bytes; acima disso o Spring Security recusa a senha. */
    public static final int MAXIMO_BYTES = 72;

    private SenhaDoPortal() {
    }

    /** Lança {@link BusinessException} com a mensagem para o cliente se a senha não servir. */
    public static void validar(String senha, String confirmacao) {
        if (senha == null || senha.length() < MINIMO) {
            throw new BusinessException("A senha deve ter pelo menos " + MINIMO + " caracteres.");
        }
        if (senha.getBytes(StandardCharsets.UTF_8).length > MAXIMO_BYTES) {
            throw new BusinessException("A senha é longa demais: o limite é de " + MAXIMO_BYTES
                    + " caracteres sem acento (letras acentuadas e ç contam como 2).");
        }
        if (!senha.equals(confirmacao)) {
            throw new BusinessException("As senhas não conferem.");
        }
    }
}
