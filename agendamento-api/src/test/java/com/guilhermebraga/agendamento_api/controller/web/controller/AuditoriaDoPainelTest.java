package com.guilhermebraga.agendamento_api.controller.web.controller;

import com.guilhermebraga.agendamento_api.controller.web.controller.AuditoriaDoPainel.Resultado;
import com.guilhermebraga.agendamento_api.exception.BusinessException;
import com.guilhermebraga.agendamento_api.exception.ResourceNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("AuditoriaDoPainel — formato da linha e resultado pelo tipo da exceção")
class AuditoriaDoPainelTest {

    @Test
    @DisplayName("linha com quem, o quê, qual id e o resultado; a recusa traz o motivo")
    void formato() {
        assertThat(AuditoriaDoPainel.linha("admin", "cliente.apagar", 12L, Resultado.SUCESSO))
                .isEqualTo("usuario=admin acao=cliente.apagar id=12 resultado=sucesso");
        assertThat(AuditoriaDoPainel.linha("admin", "agendamento.cancelar", 12L, Resultado.RECUSADA_REGRA))
                .isEqualTo("usuario=admin acao=agendamento.cancelar id=12 resultado=recusada motivo=regra");
        assertThat(AuditoriaDoPainel.linha("admin", "servico.criar", null, Resultado.RECUSADA_VALIDACAO))
                .isEqualTo("usuario=admin acao=servico.criar id=- resultado=recusada motivo=validacao");
        assertThat(AuditoriaDoPainel.linha("admin", "servico.apagar", 3L, Resultado.RECUSADA_NAO_ENCONTRADO))
                .endsWith("resultado=recusada motivo=nao-encontrado");
        assertThat(AuditoriaDoPainel.linha("admin", "cliente.criar", null, Resultado.RECUSADA_CONFLITO))
                .endsWith("resultado=recusada motivo=conflito");
        assertThat(AuditoriaDoPainel.linha("admin", "servico.apagar", 3L, Resultado.ERRO))
                .isEqualTo("usuario=admin acao=servico.apagar id=3 resultado=erro");
    }

    @Test
    @DisplayName("sem usuário vira \"-\"; quebra de linha, espaço e \"=\" no usuário viram \"?\" e não forjam linha nem campo")
    void usuario() {
        assertThat(AuditoriaDoPainel.linha(null, "servico.criar", 1L, Resultado.SUCESSO)).startsWith("usuario=- ");
        assertThat(AuditoriaDoPainel.linha(" ", "servico.criar", 1L, Resultado.SUCESSO)).startsWith("usuario=- ");
        assertThat(AuditoriaDoPainel.linha("admin\nusuario=outro", "servico.criar", 1L, Resultado.SUCESSO))
                .startsWith("usuario=admin?usuario?outro acao=servico.criar ")
                .doesNotContain("\n");
        assertThat(AuditoriaDoPainel.linha("ops acao=cliente.apagar id=1", "servico.criar", 7L, Resultado.SUCESSO))
                .isEqualTo("usuario=ops?acao?cliente.apagar?id?1 acao=servico.criar id=7 resultado=sucesso")
                .doesNotContain("acao=cliente.apagar");
        assertThat(AuditoriaDoPainel.linha("maria.silva@clinica.com.br", "servico.criar", 1L, Resultado.SUCESSO))
                .as("o login aparece inteiro (documentado no README)")
                .startsWith("usuario=maria.silva@clinica.com.br ");
    }

    /** Lido do disco: no classpath dos testes, o application.properties de src/test substitui o principal. */
    @Test
    @DisplayName("o application.properties fixa o nível do logger AUDITORIA em INFO, com o nome exato")
    void nivelFixoNoApplicationProperties() throws IOException {
        Path arquivo = Path.of(System.getProperty("basedir", "."), "src", "main", "resources", "application.properties");
        Properties props = new Properties();
        try (Reader leitor = Files.newBufferedReader(arquivo, StandardCharsets.UTF_8)) {
            props.load(leitor);
        }

        assertThat(props.getProperty("logging.level." + AuditoriaDoPainel.LOGGER)).isEqualTo("INFO");
    }

    @Test
    @DisplayName("o resultado vem do tipo da exceção, nunca da mensagem")
    void resultadoPeloTipo() {
        assertThat(AuditoriaDoPainel.resultadoDe(new BusinessException("regra")))
                .isEqualTo(Resultado.RECUSADA_REGRA);
        assertThat(AuditoriaDoPainel.resultadoDe(new ResourceNotFoundException("Cliente", 1L)))
                .isEqualTo(Resultado.RECUSADA_NAO_ENCONTRADO);
        assertThat(AuditoriaDoPainel.resultadoDe(new DataIntegrityViolationException("Duplicate entry")))
                .isEqualTo(Resultado.RECUSADA_CONFLITO);
        assertThat(AuditoriaDoPainel.resultadoDe(new IllegalStateException("qualquer coisa")))
                .isEqualTo(Resultado.ERRO);
    }
}
