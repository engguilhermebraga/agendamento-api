package com.guilhermebraga.agendamento_api.service;

import com.guilhermebraga.agendamento_api.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("SenhaDoPortal — regras da senha do cliente")
class SenhaDoPortalTest {

    @Test
    @DisplayName("aceita de 6 caracteres até 72 bytes, iguais na confirmação")
    void aceita() {
        assertThatCode(() -> SenhaDoPortal.validar("123456", "123456")).doesNotThrowAnyException();
        assertThatCode(() -> SenhaDoPortal.validar("a".repeat(72), "a".repeat(72))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("recusa curta, acima de 72 bytes (o BCrypt não aceita) e confirmação diferente")
    void recusa() {
        assertThatThrownBy(() -> SenhaDoPortal.validar("12345", "12345"))
                .isInstanceOf(BusinessException.class).hasMessageContaining("pelo menos 6");
        assertThatThrownBy(() -> SenhaDoPortal.validar(null, null)).isInstanceOf(BusinessException.class);
        // 37 "ç" = 74 bytes em UTF-8, embora sejam só 37 caracteres
        assertThatThrownBy(() -> SenhaDoPortal.validar("ç".repeat(37), "ç".repeat(37)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("longa demais");
        assertThatThrownBy(() -> SenhaDoPortal.validar("1234567", "7654321"))
                .isInstanceOf(BusinessException.class).hasMessageContaining("não conferem");
    }
}
