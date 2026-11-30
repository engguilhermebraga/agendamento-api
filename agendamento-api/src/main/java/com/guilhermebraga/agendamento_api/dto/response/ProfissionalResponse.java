package com.guilhermebraga.agendamento_api.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalTime;
import lombok.*;

import java.time.LocalDateTime;

/**
 * DTO de saída com os dados do Profissional retornados pela API.
 *
 * @author Guilherme Braga
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProfissionalResponse {

    private Long id;
    private String nome;
    private String especialidade;
    private String email;
    private String telefone;
    /** Expediente próprio; ausente quando o profissional segue o expediente geral. */
    @JsonFormat(pattern = "HH:mm")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private LocalTime horarioInicio;
    @JsonFormat(pattern = "HH:mm")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private LocalTime horarioFim;
    private LocalDateTime criadoEm;
    private LocalDateTime atualizadoEm;
}