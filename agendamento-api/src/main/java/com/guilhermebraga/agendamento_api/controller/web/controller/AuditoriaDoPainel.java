package com.guilhermebraga.agendamento_api.controller.web.controller;

import com.guilhermebraga.agendamento_api.exception.BusinessException;
import com.guilhermebraga.agendamento_api.exception.ResourceNotFoundException;
import com.guilhermebraga.agendamento_api.security.DadosPessoaisNoLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Trilha de auditoria do painel: uma linha no log {@code AUDITORIA} para cada ação que grava dados
 * (criar, editar, apagar, mudar status, cancelar e gerar link de ativação), dizendo quem fez, o quê,
 * em qual registro e o resultado, inclusive quando a ação é recusada. Exemplo:
 * <pre>usuario=admin acao=agendamento.cancelar id=12 resultado=recusada motivo=regra</pre>
 * <ul>
 *   <li><b>usuario:</b> o login de quem está no painel, inteiro (espaço, {@code =} e caracteres de
 *       controle viram {@code ?}, para o login não forjar outro campo ou outra linha);</li>
 *   <li><b>id:</b> o registro afetado (ao criar, o id novo; {@code -} quando não há);</li>
 *   <li><b>resultado:</b> {@code sucesso}, {@code recusada} (com o {@code motivo}: {@code validacao},
 *       {@code regra}, {@code nao-encontrado} ou {@code conflito}) ou {@code erro} (inesperado).</li>
 * </ul>
 * Sem dado pessoal de cliente: só o id, nunca nome, e-mail ou CPF, nem o texto da exceção (pode trazer o
 * que foi digitado) ou o link de ativação. Para ver: {@code docker compose logs -t app | grep AUDITORIA}.
 * Recusas que não chegam ao controller não geram linha: sem permissão, sem token CSRF ou um id do
 * caminho que não se converte (ex.: {@code /web/clientes/abc/deletar}). Campo de formulário que não se
 * converte gera {@code recusada motivo=validacao}.
 */
final class AuditoriaDoPainel {

    /** Nome do logger da trilha (nível fixo em {@code logging.level.AUDITORIA} no application.properties). */
    static final String LOGGER = "AUDITORIA";

    private static final Logger AUDITORIA = LoggerFactory.getLogger(LOGGER);
    private static final String SEM_VALOR = "-";

    private AuditoriaDoPainel() {
    }

    enum Resultado {
        SUCESSO("sucesso", null),
        RECUSADA_VALIDACAO("recusada", "validacao"),
        RECUSADA_REGRA("recusada", "regra"),
        RECUSADA_NAO_ENCONTRADO("recusada", "nao-encontrado"),
        RECUSADA_CONFLITO("recusada", "conflito"),
        ERRO("erro", null);

        private final String texto;

        Resultado(String resultado, String motivo) {
            this.texto = "resultado=" + resultado + (motivo == null ? "" : " motivo=" + motivo);
        }
    }

    /** A ação deu certo. {@code id}: o registro afetado (ao criar, o novo). */
    static void sucesso(String acao, Long id) {
        registrar(acao, id, Resultado.SUCESSO);
    }

    /** O formulário voltou com erro de validação ({@code @Valid}), sem chamar o service. */
    static void recusadaNaValidacao(String acao, Long id) {
        registrar(acao, id, Resultado.RECUSADA_VALIDACAO);
    }

    /** A ação lançou exceção: o resultado sai do tipo dela ({@link #resultadoDe}), nunca da mensagem. */
    static void falha(String acao, Long id, Exception e) {
        registrar(acao, id, resultadoDe(e));
    }

    static Resultado resultadoDe(Exception e) {
        if (e instanceof BusinessException) {
            return Resultado.RECUSADA_REGRA;
        }
        if (e instanceof ResourceNotFoundException) {
            return Resultado.RECUSADA_NAO_ENCONTRADO;
        }
        if (e instanceof DataIntegrityViolationException) {
            return Resultado.RECUSADA_CONFLITO;
        }
        return Resultado.ERRO;
    }

    static String linha(String usuario, String acao, Long id, Resultado resultado) {
        String quem = usuario == null || usuario.isBlank() ? SEM_VALOR
                : DadosPessoaisNoLog.semControle(usuario).replaceAll("[\\s=]", "?");
        return "usuario=" + quem + " acao=" + acao + " id=" + (id == null ? SEM_VALOR : id) + " " + resultado.texto;
    }

    private static void registrar(String acao, Long id, Resultado resultado) {
        AUDITORIA.info(linha(usuarioLogado(), acao, id, resultado));
    }

    private static String usuarioLogado() {
        Authentication autenticacao = SecurityContextHolder.getContext().getAuthentication();
        return autenticacao == null ? null : autenticacao.getName();
    }
}
