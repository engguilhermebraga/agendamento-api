package com.guilhermebraga.agendamento_api.dto.request;

import jakarta.validation.constraints.*;
import com.fasterxml.jackson.annotation.JsonFormat;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalTime;
import lombok.*;

/**
 * DTO de entrada para criação e atualização de Profissional.
 * Contém as validações dos dados recebidos pela API.
 *
 * @author Guilherme Braga
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProfissionalRequest {

    @NotBlank(message = "O nome é obrigatório.")
    @Size(min = 3, max = 100, message = "O nome deve ter entre 3 e 100 caracteres.")
    private String nome;

    @NotBlank(message = "A especialidade é obrigatória.")
    @Size(min = 3, max = 100, message = "A especialidade deve ter entre 3 e 100 caracteres.")
    private String especialidade;

    @NotBlank(message = "O e-mail é obrigatório.")
    @Email(message = "Informe um e-mail válido.")
    @Size(max = 150, message = "O e-mail deve ter no máximo 150 caracteres.")
    private String email;

    @NotBlank(message = "O telefone é obrigatório.")
    @Size(min = 10, max = 20, message = "O telefone deve ter entre 10 e 20 caracteres.")
    private String telefone;

    /** Expediente próprio (opcional, "HH:mm"): os dois juntos ou nenhum; sem eles vale o geral. */
    @JsonFormat(pattern = "HH:mm")
    @DateTimeFormat(pattern = "HH:mm")
    private LocalTime horarioInicio;

    @JsonFormat(pattern = "HH:mm")
    @DateTimeFormat(pattern = "HH:mm")
    private LocalTime horarioFim;

    /** Profissional sem expediente próprio (segue o horário geral da clínica). */
    public ProfissionalRequest(String nome, String especialidade, String email, String telefone) {
        this(nome, especialidade, email, telefone, null, null);
    }
}
