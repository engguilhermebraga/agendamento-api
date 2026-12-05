package com.guilhermebraga.agendamento_api.controller.web.controller;

import com.guilhermebraga.agendamento_api.exception.BusinessException;
import com.guilhermebraga.agendamento_api.exception.ResourceNotFoundException;
import org.slf4j.Logger;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.validation.BindingResult;
import org.springframework.validation.ObjectError;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Executa uma ação de formulário do painel e põe o resultado no flash da tela seguinte.
 * <ul>
 *   <li>Erros de validação ({@code @Valid}) e de regra de negócio mostram a mensagem do domínio;</li>
 *   <li>o banco recusando por restrição (ex.: dois cadastros com o mesmo CPF ao mesmo tempo) mostra
 *       {@link #MENSAGEM_CONFLITO}, e o log fica sem o valor duplicado ({@link #registrarConflito});</li>
 *   <li>qualquer outra exceção mostra uma mensagem genérica e vai inteira para o log
 *       (a mensagem interna pode trazer SQL ou nomes de tabelas).</li>
 * </ul>
 * Toda tentativa, aceita ou recusada, também gera a linha da trilha de auditoria ({@link AuditoriaDoPainel}).
 */
final class AcaoDoPainel {

    static final String MENSAGEM_ERRO_INESPERADO = "Erro inesperado. Tente novamente.";

    static final String MENSAGEM_CONFLITO =
            "Não foi possível salvar: os dados conflitam com outro cadastro (registro duplicado ou em uso).";

    private AcaoDoPainel() {
    }

    interface Acao {
        /** Executa e devolve o id do registro afetado (ao criar, o novo), para a auditoria. */
        Long executar();
    }

    /**
     * @param acaoAuditada nome da ação na auditoria (ex.: {@code servico.apagar})
     * @param id           registro que a ação recebeu (null ao criar), registrado quando ela é recusada
     */
    static void executar(BindingResult validacao, RedirectAttributes redirect, String mensagemSucesso,
                         Logger log, String acaoAuditada, Long id, Acao acao) {
        if (validacao != null && validacao.hasErrors()) {
            AuditoriaDoPainel.recusadaNaValidacao(acaoAuditada, id);
            redirect.addFlashAttribute("mensagemErro", validacao.getAllErrors().stream()
                    .map(ObjectError::getDefaultMessage).filter(Objects::nonNull).sorted()
                    .collect(Collectors.joining(" ")));
            return;
        }
        try {
            Long afetado = acao.executar();
            AuditoriaDoPainel.sucesso(acaoAuditada, afetado);
            redirect.addFlashAttribute("mensagemSucesso", mensagemSucesso);
        } catch (BusinessException | ResourceNotFoundException e) {
            AuditoriaDoPainel.falha(acaoAuditada, id, e);
            redirect.addFlashAttribute("mensagemErro", e.getMessage());
        } catch (DataIntegrityViolationException e) {
            AuditoriaDoPainel.falha(acaoAuditada, id, e);
            registrarConflito(log, e);
            redirect.addFlashAttribute("mensagemErro", MENSAGEM_CONFLITO);
        } catch (RuntimeException e) {
            AuditoriaDoPainel.falha(acaoAuditada, id, e);
            log.error("Erro inesperado no painel", e);
            redirect.addFlashAttribute("mensagemErro", MENSAGEM_ERRO_INESPERADO);
        }
    }

    /**
     * Restrição do banco violada (único, chave estrangeira). A mensagem do banco traz o valor
     * duplicado (e-mail, CPF), por isso o log normal tem só o tipo do erro, e o detalhe vai em
     * DEBUG (desligado fora do perfil dev), como no {@code GlobalExceptionHandler} da API.
     */
    static void registrarConflito(Logger log, DataIntegrityViolationException e) {
        log.warn("Violação de integridade no painel ({})", e.getMostSpecificCause().getClass().getSimpleName());
        log.debug("Detalhe da violação de integridade", e);
    }
}
