package com.guilhermebraga.agendamento_api.security;

import com.guilhermebraga.agendamento_api.security.LimiteDeTentativas.Regra;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;

/**
 * Limites de tentativas das páginas públicas do portal, lidos de {@code agendamento.limite.*}
 * (variáveis {@code AGENDAMENTO_LIMITE_*}), no formato {@code tentativas/janela}:
 * <ul>
 *   <li>{@code login-ip}: senhas erradas por IP (padrão 10/15m);</li>
 *   <li>{@code login-email}: senhas erradas por e-mail, vindas de qualquer IP (padrão 20/1h), com a
 *       exceção do IP limpo (ver {@link LimiteDeLogin});</li>
 *   <li>{@code cadastro-ip}: cadastros enviados por IP (padrão 5/1h);</li>
 *   <li>{@code ativacao-ip}: links de ativação inválidos por IP (padrão 20/15m).</li>
 * </ul>
 * O IP é o {@code remoteAddr} da requisição. Atrás de proxy, ele só é o do cliente com
 * {@code server.forward-headers-strategy=native} (ver README).
 */
@ConfigurationProperties("agendamento.limite")
public class LimitesDoPortal {

    private final LimiteDeLogin login;
    private final LimiteDeTentativas cadastroPorIp;
    private final LimiteDeTentativas ativacaoPorIp;

    public LimitesDoPortal(@DefaultValue("10/15m") String loginIp,
                           @DefaultValue("20/1h") String loginEmail,
                           @DefaultValue("5/1h") String cadastroIp,
                           @DefaultValue("20/15m") String ativacaoIp) {
        Clock relogio = Clock.systemUTC();
        login = new LimiteDeLogin("login do portal", "e-mail",
                Regra.ler("agendamento.limite.login-ip", loginIp),
                Regra.ler("agendamento.limite.login-email", loginEmail), relogio);
        cadastroPorIp = new LimiteDeTentativas("cadastro por IP",
                Regra.ler("agendamento.limite.cadastro-ip", cadastroIp), LimiteDeLogin.MAX_CHAVES, true, relogio);
        ativacaoPorIp = new LimiteDeTentativas("ativação por IP",
                Regra.ler("agendamento.limite.ativacao-ip", ativacaoIp), LimiteDeLogin.MAX_CHAVES, true, relogio);
    }

    /** Conta uma tentativa de login antes de conferir a senha (ver {@link LimiteDeLogin#tentar}). */
    public Optional<Duration> tentarLogin(String ip, String email) {
        return login.tentar(ip, email);
    }

    /** Senha certa: a tentativa não conta para o IP, e o contador do e-mail zera. */
    public void loginAceito(String ip, String email) {
        login.aceito(ip, email);
    }

    /** Conta um envio do cadastro, antes de processar. */
    public Optional<Duration> tentarCadastro(String ip) {
        return cadastroPorIp.tentar(LimiteDeLogin.chaveDoIp(ip));
    }

    /**
     * O envio voltou por erro de digitação (senha curta, CPF incompleto) sem consultar o banco:
     * não conta. Contam os cadastros feitos, os recusados pela proteção contra robôs
     * ({@link ArmadilhaDeRobos}) e os recusados por e-mail ou CPF já existente.
     */
    public void cadastroComErroDeDigitacao(String ip) {
        cadastroPorIp.devolver(LimiteDeLogin.chaveDoIp(ip));
    }

    /** Conta uma abertura ou envio da página de ativação, antes de conferir o link. */
    public Optional<Duration> tentarAtivacao(String ip) {
        return ativacaoPorIp.tentar(LimiteDeLogin.chaveDoIp(ip));
    }

    /** O link era válido: a tentativa não conta (o limite é só para links inválidos). */
    public void ativacaoValida(String ip) {
        ativacaoPorIp.devolver(LimiteDeLogin.chaveDoIp(ip));
    }
}
