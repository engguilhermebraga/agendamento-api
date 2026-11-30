package com.guilhermebraga.agendamento_api.security;

import com.guilhermebraga.agendamento_api.security.LimiteDeTentativas.Regra;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;

/**
 * Limites de tentativas das páginas públicas do portal, lidos de {@code agendamento.limite.*}
 * (variáveis {@code AGENDAMENTO_LIMITE_*}), no formato {@code tentativas/janela}:
 * <ul>
 *   <li>{@code login-ip}: senhas erradas por IP (padrão 10/15m);</li>
 *   <li>{@code login-email}: senhas erradas por e-mail, vindas de qualquer IP (padrão 20/1h). Com o
 *       e-mail bloqueado, um IP sem erros na janela ainda pode tentar: o dono da conta entra de casa
 *       ou do celular, e cada IP do atacante fica com um só chute contra esse e-mail;</li>
 *   <li>{@code cadastro-ip}: cadastros enviados por IP (padrão 5/1h);</li>
 *   <li>{@code ativacao-ip}: links de ativação inválidos por IP (padrão 20/15m).</li>
 * </ul>
 * O IP é o {@code remoteAddr} da requisição. Atrás de proxy, ele só é o do cliente com
 * {@code server.forward-headers-strategy=native} (ver README). Endereços IPv6 contam pela rede
 * {@code /64}: uma única conexão costuma receber a faixa inteira, e cada endereço dela teria o
 * próprio limite.
 */
@ConfigurationProperties("agendamento.limite")
public class LimitesDoPortal {

    /** Teto de chaves guardadas por limite, para a memória não crescer sem fim. */
    static final int MAX_CHAVES = 10_000;
    /** Tamanho máximo de um e-mail; chaves maiores são cortadas (não ocupam memória à toa). */
    private static final int MAX_EMAIL = 254;

    private final LimiteDeTentativas loginPorIp;
    private final LimiteDeTentativas loginPorEmail;
    private final LimiteDeTentativas cadastroPorIp;
    private final LimiteDeTentativas ativacaoPorIp;

    public LimitesDoPortal(@DefaultValue("10/15m") String loginIp,
                           @DefaultValue("20/1h") String loginEmail,
                           @DefaultValue("5/1h") String cadastroIp,
                           @DefaultValue("20/15m") String ativacaoIp) {
        Clock relogio = Clock.systemUTC();
        loginPorIp = new LimiteDeTentativas("login por IP",
                Regra.ler("agendamento.limite.login-ip", loginIp), MAX_CHAVES, true, relogio);
        loginPorEmail = new LimiteDeTentativas("login por e-mail",
                Regra.ler("agendamento.limite.login-email", loginEmail), MAX_CHAVES, false, relogio);
        cadastroPorIp = new LimiteDeTentativas("cadastro por IP",
                Regra.ler("agendamento.limite.cadastro-ip", cadastroIp), MAX_CHAVES, true, relogio);
        ativacaoPorIp = new LimiteDeTentativas("ativação por IP",
                Regra.ler("agendamento.limite.ativacao-ip", ativacaoIp), MAX_CHAVES, true, relogio);
    }

    /**
     * Conta uma tentativa de login antes de conferir a senha (assim, várias requisições em paralelo
     * não passam todas antes da primeira falhar). Bloqueado, nem a senha certa entra.
     * <p>
     * Exceção: com o e-mail bloqueado, um IP sem nenhum erro na janela ainda tenta. Sem ela, quem
     * errasse a senha de um cliente a partir de 2 IPs travaria a conta dele por uma hora, toda hora.
     *
     * @return vazio se pode tentar; senão, quanto falta para liberar
     */
    public Optional<Duration> tentarLogin(String ip, String email) {
        String chaveIp = chaveDoIp(ip);
        Optional<Duration> porIp = loginPorIp.tentar(chaveIp);
        if (porIp.isPresent()) {
            return porIp;
        }
        Optional<Duration> porEmail = loginPorEmail.tentar(chaveDoEmail(email));
        if (porEmail.isPresent()) {
            if (loginPorIp.tentativas(chaveIp) == 1) {
                return Optional.empty(); // IP limpo: esta é a única tentativa dele na janela
            }
            loginPorIp.devolver(chaveIp); // recusada sem conferir a senha: não conta contra o IP
        }
        return porEmail;
    }

    /** Senha certa: a tentativa não conta para o IP, e o contador do e-mail zera. */
    public void loginAceito(String ip, String email) {
        loginPorIp.devolver(chaveDoIp(ip));
        loginPorEmail.limpar(chaveDoEmail(email));
    }

    /** Conta um envio do cadastro, antes de processar. */
    public Optional<Duration> tentarCadastro(String ip) {
        return cadastroPorIp.tentar(chaveDoIp(ip));
    }

    /**
     * O envio voltou por erro de digitação (senha curta, CPF incompleto) sem consultar o banco:
     * não conta. Contam os cadastros feitos e os recusados por e-mail ou CPF já existente.
     */
    public void cadastroComErroDeDigitacao(String ip) {
        cadastroPorIp.devolver(chaveDoIp(ip));
    }

    /** Conta uma abertura ou envio da página de ativação, antes de conferir o link. */
    public Optional<Duration> tentarAtivacao(String ip) {
        return ativacaoPorIp.tentar(chaveDoIp(ip));
    }

    /** O link era válido: a tentativa não conta (o limite é só para links inválidos). */
    public void ativacaoValida(String ip) {
        ativacaoPorIp.devolver(chaveDoIp(ip));
    }

    /** "Muitas tentativas. Tente de novo em 15 minutos." (arredonda para cima, mínimo 1 minuto). */
    public static String mensagem(Duration espera) {
        long minutos = Math.max(1, (espera.toSeconds() + 59) / 60);
        return "Muitas tentativas. Tente de novo em " + minutos + (minutos == 1 ? " minuto." : " minutos.");
    }

    /**
     * Forma canônica do e-mail para o contador: sem acentos, sem espaços (de nenhum tipo) e em
     * minúsculas. O MySQL compara e-mails ignorando acentos e maiúsculas, então "víctor@x.com" e
     * "victor@x.com" acham o mesmo cliente; se contassem separado, cada variação teria o próprio limite.
     */
    static String chaveDoEmail(String email) {
        if (email == null) {
            return "";
        }
        String curto = email.length() > MAX_EMAIL * 4 ? email.substring(0, MAX_EMAIL * 4) : email;
        String chave = Normalizer.normalize(curto, Normalizer.Form.NFKD)
                .replaceAll("[\\p{M}\\p{Z}\\p{C}\\s]", "")
                .toLowerCase(Locale.ROOT);
        return chave.length() > MAX_EMAIL ? chave.substring(0, MAX_EMAIL) : chave;
    }

    /** IPv4 como veio; IPv6 pela rede /64 (ex.: {@code 2001:db8:0:1::/64}). */
    static String chaveDoIp(String ip) {
        if (ip == null || ip.indexOf(':') < 0) {
            return ip == null ? "" : ip;
        }
        try {
            // remoteAddr é sempre um endereço literal: não há consulta de DNS aqui
            InetAddress endereco = InetAddress.getByName(ip);
            if (endereco instanceof Inet6Address v6) {
                byte[] b = v6.getAddress();
                StringBuilder rede = new StringBuilder();
                for (int i = 0; i < 8; i += 2) {
                    rede.append(Integer.toHexString(((b[i] & 0xff) << 8) | (b[i + 1] & 0xff))).append(':');
                }
                return rede.append(":/64").toString();
            }
            return endereco.getHostAddress(); // IPv4 escrito como ::ffff:1.2.3.4
        } catch (UnknownHostException e) {
            return ip;
        }
    }
}
