package com.guilhermebraga.agendamento_api.controller.web.controller;

import com.guilhermebraga.agendamento_api.exception.BusinessException;
import com.guilhermebraga.agendamento_api.exception.ResourceNotFoundException;
import org.slf4j.Logger;
import org.springframework.validation.BindingResult;
import org.springframework.validation.ObjectError;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Executa uma ação de formulário do painel e põe o resultado no flash da tela seguinte.
 * <ul>
 *   <li>Erros de validação ({@code @Valid}) e de regra de negócio mostram a mensagem do domínio;</li>
 *   <li>qualquer outra exceção mostra uma mensagem genérica e vai inteira para o log
 *       (a mensagem interna pode trazer SQL ou nomes de tabelas).</li>
 * </ul>
 */
final class AcaoDoPainel {

    static final String MENSAGEM_ERRO_INESPERADO = "Erro inesperado. Tente novamente.";

    private AcaoDoPainel() {
    }

    interface Acao {
        void executar();
    }

    static void executar(BindingResult validacao, RedirectAttributes redirect, String mensagemSucesso,
                         Logger log, Acao acao) {
        if (validacao != null && validacao.hasErrors()) {
            redirect.addFlashAttribute("mensagemErro", validacao.getAllErrors().stream()
                    .map(ObjectError::getDefaultMessage).filter(Objects::nonNull).sorted()
                    .collect(Collectors.joining(" ")));
            return;
        }
        try {
            acao.executar();
            redirect.addFlashAttribute("mensagemSucesso", mensagemSucesso);
        } catch (BusinessException | ResourceNotFoundException e) {
            redirect.addFlashAttribute("mensagemErro", e.getMessage());
        } catch (RuntimeException e) {
            log.error("Erro inesperado no painel", e);
            redirect.addFlashAttribute("mensagemErro", MENSAGEM_ERRO_INESPERADO);
        }
    }
}
