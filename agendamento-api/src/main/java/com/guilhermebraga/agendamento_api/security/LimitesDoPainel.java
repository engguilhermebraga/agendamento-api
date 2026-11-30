package com.guilhermebraga.agendamento_api.security;

import com.guilhermebraga.agendamento_api.security.LimiteDeTentativas.Regra;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;

/**
 * Limite de senhas erradas no login da equipe da clínica, lido de {@code agendamento.limite.painel.*}
 * (variáveis {@code AGENDAMENTO_LIMITE_PAINEL_*}), no formato {@code tentativas/janela}:
 * <ul>
 *   <li>{@code login-ip}: senhas erradas por IP (padrão 10/15m);</li>
 *   <li>{@code login-usuario}: senhas erradas por usuário, vindas de qualquer IP (padrão 20/1h), com
 *       a exceção do IP limpo (ver {@link LimiteDeLogin}).</li>
 * </ul>
 * O login do painel ({@code /web/login}) e o da API ({@code /api/v1/auth/login}) usam os mesmos
 * usuários e dividem estes contadores: quem foi bloqueado num não ganha tentativas novas no outro.
 * São separados dos do portal, para erros de clientes não travarem a equipe.
 */
@ConfigurationProperties("agendamento.limite.painel")
public class LimitesDoPainel {

    private final LimiteDeLogin login;

    public LimitesDoPainel(@DefaultValue("10/15m") String loginIp,
                           @DefaultValue("20/1h") String loginUsuario) {
        login = new LimiteDeLogin("login do painel e da API", "usuário",
                Regra.ler("agendamento.limite.painel.login-ip", loginIp),
                Regra.ler("agendamento.limite.painel.login-usuario", loginUsuario), Clock.systemUTC());
    }

    /** Conta uma tentativa antes de conferir a senha (ver {@link LimiteDeLogin#tentar}). */
    public Optional<Duration> tentarLogin(String ip, String usuario) {
        return login.tentar(ip, usuario);
    }

    /** Senha certa: a tentativa não conta para o IP, e o contador do usuário zera. */
    public void loginAceito(String ip, String usuario) {
        login.aceito(ip, usuario);
    }
}
