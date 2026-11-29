package com.guilhermebraga.agendamento_api.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Usuários de acesso ao painel e à API, lidos de variáveis de ambiente.
 * <ul>
 *   <li><b>Admin</b> ({@code ROLE_ADMIN}): {@code ADMIN_USERNAME} e {@code ADMIN_PASSWORD}. Obrigatório.</li>
 *   <li><b>Usuário comum</b> ({@code ROLE_USER}, só leitura na API): {@code USER_USERNAME} e
 *       {@code USER_PASSWORD}. Opcional: sem as duas variáveis, não é criado.</li>
 * </ul>
 * Nos perfis {@code dev} ou {@code test} (sem {@code prod} junto), quem não tiver as variáveis
 * usa as credenciais de demonstração ({@code admin/admin123} e {@code user/user123}).
 * Em qualquer outro perfil, a aplicação não sobe sem o admin.
 * <p>
 * Credenciais informadas precisam ter as duas variáveis, senha com pelo menos 12 caracteres e
 * no máximo 72 bytes (limite do BCrypt), sem espaço nas pontas, e não podem usar as senhas de
 * demonstração. Os nomes dos dois usuários precisam ser diferentes (sem diferenciar maiúsculas). As senhas são guardadas só com hash
 * BCrypt e nunca vão para o log.
 */
@Component
public class UsuariosIniciais {

    private static final Logger log = LoggerFactory.getLogger(UsuariosIniciais.class);

    static final int TAMANHO_MINIMO_SENHA = 12;
    /** O BCrypt só aceita senhas de até 72 bytes. */
    static final int TAMANHO_MAXIMO_SENHA_BYTES = 72;

    /** Credenciais de demonstração só em dev/test, e nunca se o perfil prod também estiver ativo. */
    private static final Profiles PERFIS_DEMONSTRACAO = Profiles.of("(dev | test) & !prod");

    private static final String ADMIN_DEMO = "admin";
    private static final String ADMIN_DEMO_SENHA = "admin123";
    private static final String USER_DEMO = "user";
    private static final String USER_DEMO_SENHA = "user123";
    private static final Set<String> SENHAS_DEMONSTRACAO = Set.of(ADMIN_DEMO_SENHA, USER_DEMO_SENHA);

    private final List<UserDetails> usuarios = new ArrayList<>();
    private final List<String> credenciaisDemonstracao = new ArrayList<>();

    public UsuariosIniciais(Environment environment, PasswordEncoder encoder) {
        boolean demonstracao = environment.acceptsProfiles(PERFIS_DEMONSTRACAO);

        Credencial admin = ler(environment, "admin", "ADMIN");
        Credencial user = ler(environment, "user", "USER");

        boolean adminDemonstracao = admin.vazia();
        if (adminDemonstracao) {
            if (!demonstracao) {
                throw new IllegalStateException(
                    "ADMIN_USERNAME e ADMIN_PASSWORD não definidos. Defina as duas variáveis de ambiente "
                    + "(senha com pelo menos " + TAMANHO_MINIMO_SENHA + " caracteres) para subir a aplicação.");
            }
            admin = new Credencial("ADMIN", ADMIN_DEMO, ADMIN_DEMO_SENHA);
            credenciaisDemonstracao.add(ADMIN_DEMO + " / " + ADMIN_DEMO_SENHA);
        } else {
            admin.validar();
        }

        if (user.vazia()) {
            // O user de demonstração só entra se não colidir com o admin configurado (ex.: ADMIN_USERNAME=user)
            if (demonstracao && !mesmoNome(USER_DEMO, admin.username())) {
                user = new Credencial("USER", USER_DEMO, USER_DEMO_SENHA);
                credenciaisDemonstracao.add(USER_DEMO + " / " + USER_DEMO_SENHA);
            } else {
                user = null;
            }
        } else {
            user.validar();
        }

        // O InMemoryUserDetailsManager ignora maiúsculas/minúsculas no nome
        if (user != null && mesmoNome(user.username(), admin.username())) {
            String origemAdmin = adminDemonstracao
                    ? "o admin de demonstração (defina ADMIN_USERNAME e ADMIN_PASSWORD)" : "ADMIN_USERNAME";
            throw new IllegalStateException(
                "USER_USERNAME não pode ter o mesmo nome que " + origemAdmin + " (\"" + user.username()
                + "\", sem diferenciar maiúsculas de minúsculas).");
        }

        usuarios.add(admin.criar(encoder, "ADMIN"));
        if (user != null) {
            usuarios.add(user.criar(encoder, "USER"));
        }

        if (!credenciaisDemonstracao.isEmpty()) {
            log.warn("Usando credenciais de demonstração para: {} (só para dev/test). "
                    + "Em produção defina ADMIN_USERNAME e ADMIN_PASSWORD.",
                    credenciaisDemonstracao.stream().map(c -> c.substring(0, c.indexOf(' '))).toList());
        }
    }

    /** Usuários com a senha já em hash, prontos para o {@code UserDetailsService}. */
    public List<UserDetails> getUsuarios() {
        return List.copyOf(usuarios);
    }

    /** Credenciais de demonstração em uso ("usuario / senha"), para o aviso da tela de login. Vazio fora de dev/test. */
    public List<String> getCredenciaisDemonstracao() {
        return List.copyOf(credenciaisDemonstracao);
    }

    private static boolean mesmoNome(String a, String b) {
        return a.toLowerCase(Locale.ROOT).equals(b.toLowerCase(Locale.ROOT));
    }

    private static Credencial ler(Environment environment, String chave, String prefixo) {
        String username = environment.getProperty("seguranca." + chave + ".username", "").trim();
        String password = environment.getProperty("seguranca." + chave + ".password", "");
        return new Credencial(prefixo, username, password);
    }

    private record Credencial(String prefixo, String username, String password) {

        boolean vazia() {
            return username.isEmpty() && password.isBlank();
        }

        void validar() {
            if (username.isEmpty() || password.isBlank()) {
                throw new IllegalStateException(
                    prefixo + "_USERNAME e " + prefixo + "_PASSWORD precisam ser definidos juntos "
                    + "(falta " + prefixo + (username.isEmpty() ? "_USERNAME" : "_PASSWORD") + ").");
            }
            if (!password.equals(password.strip())) {
                throw new IllegalStateException(
                    prefixo + "_PASSWORD tem espaço ou quebra de linha no início ou no fim "
                    + "(comum em arquivos .env editados no Windows). Remova-os.");
            }
            if (password.length() < TAMANHO_MINIMO_SENHA) {
                throw new IllegalStateException(
                    prefixo + "_PASSWORD muito curta: use pelo menos " + TAMANHO_MINIMO_SENHA + " caracteres.");
            }
            if (password.getBytes(StandardCharsets.UTF_8).length > TAMANHO_MAXIMO_SENHA_BYTES) {
                throw new IllegalStateException(
                    prefixo + "_PASSWORD muito longa: o BCrypt aceita no máximo "
                    + TAMANHO_MAXIMO_SENHA_BYTES + " bytes.");
            }
            if (SENHAS_DEMONSTRACAO.contains(password)) {
                throw new IllegalStateException(
                    prefixo + "_PASSWORD não pode ser uma senha de demonstração (admin123/user123).");
            }
        }

        UserDetails criar(PasswordEncoder encoder, String papel) {
            return User.builder()
                    .username(username)
                    .password(encoder.encode(password))
                    .roles(papel)
                    .build();
        }

        /** Nunca expõe a senha (o toString padrão do record a mostraria). */
        @Override
        public String toString() {
            return "Credencial[" + prefixo + ", " + username + "]";
        }
    }
}
