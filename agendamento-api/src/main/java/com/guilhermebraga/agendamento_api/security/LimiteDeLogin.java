package com.guilhermebraga.agendamento_api.security;

import com.guilhermebraga.agendamento_api.security.LimiteDeTentativas.Regra;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;

/**
 * Limite de senhas erradas numa tela de login, contado por IP e por conta (e-mail ou usuário).
 * Reaproveitável em qualquer login: o portal usa um, o painel e a API dividem outro.
 * <ul>
 *   <li>A tentativa conta <b>antes</b> de conferir a senha: várias requisições em paralelo não
 *       passam todas antes da primeira falhar. O acerto é devolvido e zera o contador da conta.</li>
 *   <li>Bloqueado, nem a senha certa entra.</li>
 *   <li>Exceção do IP limpo: com a conta bloqueada, um IP sem nenhum erro na janela ainda tenta uma
 *       vez. Sem ela, quem errasse a senha de alguém a partir de 2 IPs trancaria a conta dele por uma
 *       hora, toda hora. Cada IP do atacante fica com um só chute contra essa conta.</li>
 *   <li>IPv6 conta pela rede {@code /64} (uma conexão costuma receber a faixa inteira). A conta conta
 *       sem acentos, espaços e maiúsculas, como o MySQL e o login do painel comparam.</li>
 *   <li>O log mostra o IP bloqueado, nunca a conta.</li>
 * </ul>
 */
public class LimiteDeLogin {

    /** Teto de chaves guardadas por contador, para a memória não crescer sem fim. */
    static final int MAX_CHAVES = 10_000;
    /** Tamanho máximo da conta (o de um e-mail); chaves maiores são cortadas. */
    private static final int MAX_CONTA = 254;

    private final LimiteDeTentativas porIp;
    private final LimiteDeTentativas porConta;

    /**
     * @param nome  nome do login, para o log (ex.: "login do portal")
     * @param conta como a conta se chama nesse login, para o log (ex.: "e-mail", "usuário")
     */
    public LimiteDeLogin(String nome, String conta, Regra regraPorIp, Regra regraPorConta, Clock relogio) {
        porIp = new LimiteDeTentativas(nome + " por IP", regraPorIp, MAX_CHAVES, true, relogio);
        porConta = new LimiteDeTentativas(nome + " por " + conta, regraPorConta, MAX_CHAVES, false, relogio);
    }

    /**
     * Conta uma tentativa, antes de conferir a senha.
     *
     * @return vazio se pode tentar; senão, quanto falta para liberar
     */
    public Optional<Duration> tentar(String ip, String conta) {
        String chaveIp = chaveDoIp(ip);
        Optional<Duration> esperaIp = porIp.tentar(chaveIp);
        if (esperaIp.isPresent()) {
            return esperaIp;
        }
        Optional<Duration> esperaConta = porConta.tentar(chaveDaConta(conta));
        if (esperaConta.isPresent()) {
            if (porIp.tentativas(chaveIp) == 1) {
                return Optional.empty(); // IP limpo: esta é a única tentativa dele na janela
            }
            porIp.devolver(chaveIp); // recusada sem conferir a senha: não conta contra o IP
        }
        return esperaConta;
    }

    /** Senha certa: a tentativa não conta para o IP, e o contador da conta zera. */
    public void aceito(String ip, String conta) {
        porIp.devolver(chaveDoIp(ip));
        porConta.limpar(chaveDaConta(conta));
    }

    /** "Muitas tentativas. Tente de novo em 15 minutos." (arredonda para cima, mínimo 1 minuto). */
    public static String mensagem(Duration espera) {
        long minutos = Math.max(1, (espera.toSeconds() + 59) / 60);
        return "Muitas tentativas. Tente de novo em " + minutos + (minutos == 1 ? " minuto." : " minutos.");
    }

    /** Resposta de bloqueio: status 429 (Too Many Requests) e Retry-After em segundos. */
    public static void marcarMuitasTentativas(HttpServletResponse response, Duration espera) {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, retryAfter(espera));
    }

    /** Valor do cabeçalho Retry-After: segundos até liberar, pelo menos 1. */
    public static String retryAfter(Duration espera) {
        return String.valueOf(Math.max(1, espera.toSeconds()));
    }

    /**
     * Forma canônica da conta para o contador: sem acentos, sem espaços (de nenhum tipo) e em
     * minúsculas. O MySQL compara e-mails ignorando acentos e maiúsculas, então "víctor@x.com" e
     * "victor@x.com" acham o mesmo cliente; se contassem separado, cada variação teria o próprio limite.
     */
    static String chaveDaConta(String conta) {
        if (conta == null) {
            return "";
        }
        String curto = conta.length() > MAX_CONTA * 4 ? conta.substring(0, MAX_CONTA * 4) : conta;
        String chave = Normalizer.normalize(curto, Normalizer.Form.NFKD)
                .replaceAll("[\\p{M}\\p{Z}\\p{C}\\s]", "")
                .toLowerCase(Locale.ROOT);
        return chave.length() > MAX_CONTA ? chave.substring(0, MAX_CONTA) : chave;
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
