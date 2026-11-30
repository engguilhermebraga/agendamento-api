package com.guilhermebraga.agendamento_api.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

/**
 * Link de ativação do portal gerado para um cliente. Entregue ao cliente por um canal de confiança
 * (WhatsApp, e-mail): quem tiver o link define a senha da conta.
 */
@Schema(description = "Link de uso único para o cliente criar ou redefinir a senha do portal")
public record LinkAtivacaoResponse(
        @Schema(example = "http://localhost:8081/portal/ativar?token=...") String link,
        @Schema(description = "Depois disso o link deixa de funcionar") LocalDateTime validoAte,
        @Schema(description = "true se o cliente já tinha senha (o link redefine a senha)") boolean redefinicao) {
}
