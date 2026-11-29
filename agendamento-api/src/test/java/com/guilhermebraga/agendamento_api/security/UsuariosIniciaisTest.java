package com.guilhermebraga.agendamento_api.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;

import static org.assertj.core.api.Assertions.*;

/**
 * Testes unitários do {@link UsuariosIniciais}: credenciais por variável de ambiente,
 * bloqueio das credenciais de demonstração fora de dev/test e hash BCrypt.
 * <p>
 * O Spring Security 7 acrescenta a autoridade {@code FACTOR_PASSWORD} ao autenticar com
 * senha, por isso os testes verificam o papel com {@code contains} e não {@code containsExactly}.
 */
@DisplayName("UsuariosIniciais — credenciais do admin e do usuário comum")
class UsuariosIniciaisTest {

    private static final String SENHA_ADMIN = "senha-admin-forte-123";
    private static final String SENHA_USER = "senha-user-forte-456";

    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);

    private static MockEnvironment ambiente(String... perfis) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(perfis);
        return env;
    }

    private static MockEnvironment comAdmin(MockEnvironment env, String username, String password) {
        return env.withProperty("seguranca.admin.username", username)
                  .withProperty("seguranca.admin.password", password);
    }

    private static MockEnvironment comUser(MockEnvironment env, String username, String password) {
        return env.withProperty("seguranca.user.username", username)
                  .withProperty("seguranca.user.password", password);
    }

    private Authentication autenticar(UsuariosIniciais usuarios, String username, String senha) {
        DaoAuthenticationProvider provider =
                new DaoAuthenticationProvider(new InMemoryUserDetailsManager(usuarios.getUsuarios()));
        provider.setPasswordEncoder(encoder);
        return provider.authenticate(new UsernamePasswordAuthenticationToken(username, senha));
    }

    private static UserDetails usuario(UsuariosIniciais usuarios, String username) {
        return usuarios.getUsuarios().stream()
                .filter(u -> u.getUsername().equals(username))
                .findFirst()
                .orElseThrow();
    }

    // ---------- prod: falha sem credenciais válidas ----------

    @Test
    @DisplayName("prod sem ADMIN_USERNAME/ADMIN_PASSWORD: não sobe")
    void prodSemAdminFalha() {
        assertThatThrownBy(() -> new UsuariosIniciais(ambiente("prod"), encoder))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ADMIN_USERNAME")
                .hasMessageContaining("ADMIN_PASSWORD");
    }

    @Test
    @DisplayName("sem perfil ativo ou com prod e dev juntos: não sobe sem admin")
    void semPerfilOuProdComDevFalha() {
        assertThatThrownBy(() -> new UsuariosIniciais(ambiente(), encoder))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ADMIN_USERNAME");
        assertThatThrownBy(() -> new UsuariosIniciais(ambiente("prod", "dev"), encoder))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ADMIN_USERNAME");
    }

    @Test
    @DisplayName("prod com só uma das variáveis do admin, ou senha em branco: não sobe")
    void prodComAdminIncompletoFalha() {
        assertThatThrownBy(() -> new UsuariosIniciais(comAdmin(ambiente("prod"), "gestor", ""), encoder))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("falta ADMIN_PASSWORD");
        assertThatThrownBy(() -> new UsuariosIniciais(comAdmin(ambiente("prod"), "gestor", "   "), encoder))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("falta ADMIN_PASSWORD");
        assertThatThrownBy(() -> new UsuariosIniciais(comAdmin(ambiente("prod"), " ", SENHA_ADMIN), encoder))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("falta ADMIN_USERNAME");
    }

    @Test
    @DisplayName("prod com senha de demonstração: não sobe")
    void prodComSenhaDeDemonstracaoFalha() {
        // admin123 tem menos de 12 caracteres; a checagem de tamanho já barra
        assertThatThrownBy(() -> new UsuariosIniciais(comAdmin(ambiente("prod"), "admin", "admin123"), encoder))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ADMIN_PASSWORD");
        assertThatThrownBy(() -> new UsuariosIniciais(comAdmin(ambiente("prod"), "admin", "user123"), encoder))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ADMIN_PASSWORD");
    }

    @Test
    @DisplayName("senha curta (< 12) ou longa demais para o BCrypt (> 72 bytes): não sobe")
    void senhaForaDoTamanhoFalha() {
        assertThatThrownBy(() -> new UsuariosIniciais(comAdmin(ambiente("prod"), "gestor", "curta-11chr"), encoder))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("muito curta");
        assertThatThrownBy(() -> new UsuariosIniciais(comAdmin(ambiente("prod"), "gestor", "x".repeat(73)), encoder))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("72 bytes");
        // 12 caracteres e 72 bytes são aceitos
        assertThatCode(() -> new UsuariosIniciais(comAdmin(ambiente("prod"), "gestor", "12caracteres"), encoder))
                .doesNotThrowAnyException();
        assertThatCode(() -> new UsuariosIniciais(comAdmin(ambiente("prod"), "gestor", "x".repeat(72)), encoder))
                .doesNotThrowAnyException();
    }

    // ---------- prod: autentica com as variáveis ----------

    @Test
    @DisplayName("prod com as variáveis: admin autentica com ROLE_ADMIN e a senha fica em BCrypt")
    void prodComAdminAutentica() {
        UsuariosIniciais usuarios = new UsuariosIniciais(comAdmin(ambiente("prod"), "gestor", SENHA_ADMIN), encoder);

        Authentication auth = autenticar(usuarios, "gestor", SENHA_ADMIN);
        assertThat(auth.isAuthenticated()).isTrue();
        assertThat(auth.getAuthorities()).extracting(GrantedAuthority::getAuthority).contains("ROLE_ADMIN").doesNotContain("ROLE_USER");

        String hash = usuario(usuarios, "gestor").getPassword();
        assertThat(hash).startsWith("$2").doesNotContain(SENHA_ADMIN);
        assertThatThrownBy(() -> autenticar(usuarios, "gestor", "senha-errada-123"))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test
    @DisplayName("prod sem USER_*: só o admin existe e as credenciais de demonstração não valem")
    void prodSemUsuarioComum() {
        UsuariosIniciais usuarios = new UsuariosIniciais(comAdmin(ambiente("prod"), "gestor", SENHA_ADMIN), encoder);

        assertThat(usuarios.getUsuarios()).extracting(UserDetails::getUsername).containsExactly("gestor");
        assertThat(usuarios.getCredenciaisDemonstracao()).isEmpty();
        assertThatThrownBy(() -> autenticar(usuarios, "admin", "admin123")).isInstanceOf(BadCredentialsException.class);
        assertThatThrownBy(() -> autenticar(usuarios, "user", "user123")).isInstanceOf(BadCredentialsException.class);
    }

    @Test
    @DisplayName("prod com USER_*: usuário comum autentica com ROLE_USER")
    void prodComUsuarioComum() {
        MockEnvironment env = comUser(comAdmin(ambiente("prod"), "gestor", SENHA_ADMIN), "leitor", SENHA_USER);
        UsuariosIniciais usuarios = new UsuariosIniciais(env, encoder);

        Authentication auth = autenticar(usuarios, "leitor", SENHA_USER);
        assertThat(auth.getAuthorities()).extracting(GrantedAuthority::getAuthority).contains("ROLE_USER").doesNotContain("ROLE_ADMIN");
    }

    @Test
    @DisplayName("prod com USER_* incompleto ou nome igual ao do admin: não sobe")
    void prodComUsuarioComumInvalidoFalha() {
        assertThatThrownBy(() -> new UsuariosIniciais(
                comUser(comAdmin(ambiente("prod"), "gestor", SENHA_ADMIN), "leitor", ""), encoder))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("falta USER_PASSWORD");
        assertThatThrownBy(() -> new UsuariosIniciais(
                comUser(comAdmin(ambiente("prod"), "gestor", SENHA_ADMIN), "gestor", SENHA_USER), encoder))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("mesmo nome");
    }

    @Test
    @DisplayName("nomes que só diferem em maiúsculas contam como iguais: não sobe com mensagem clara")
    void nomesIguaisSemDiferenciarMaiusculasFalha() {
        assertThatThrownBy(() -> new UsuariosIniciais(
                comUser(comAdmin(ambiente("prod"), "Gestor", SENHA_ADMIN), "gestor", SENHA_USER), encoder))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("USER_USERNAME").hasMessageContaining("ADMIN_USERNAME");
    }

    @Test
    @DisplayName("senha com espaço ou quebra de linha nas pontas (.env do Windows): não sobe")
    void senhaComEspacoNasPontasFalha() {
        assertThatThrownBy(() -> new UsuariosIniciais(comAdmin(ambiente("prod"), "gestor", SENHA_ADMIN + "\r"), encoder))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("quebra de linha");
        assertThatThrownBy(() -> new UsuariosIniciais(comAdmin(ambiente("prod"), "gestor", " " + SENHA_ADMIN), encoder))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("espaço");
    }

    // ---------- dev/test: credenciais de demonstração ----------

    @Test
    @DisplayName("dev ou test sem as variáveis: admin/admin123 e user/user123 continuam valendo")
    void devUsaCredenciaisDeDemonstracao() {
        for (String perfil : new String[]{"dev", "test"}) {
            UsuariosIniciais usuarios = new UsuariosIniciais(ambiente(perfil), encoder);

            assertThat(autenticar(usuarios, "admin", "admin123").getAuthorities())
                    .extracting(GrantedAuthority::getAuthority).contains("ROLE_ADMIN").doesNotContain("ROLE_USER");
            assertThat(autenticar(usuarios, "user", "user123").getAuthorities())
                    .extracting(GrantedAuthority::getAuthority).contains("ROLE_USER").doesNotContain("ROLE_ADMIN");
            assertThat(usuarios.getCredenciaisDemonstracao())
                    .containsExactly("admin / admin123", "user / user123");
            assertThat(usuario(usuarios, "admin").getPassword()).startsWith("$2");
        }
    }

    @Test
    @DisplayName("dev com ADMIN_*: usa as variáveis e mantém só o user de demonstração")
    void devComAdminDefinido() {
        UsuariosIniciais usuarios = new UsuariosIniciais(comAdmin(ambiente("dev"), "gestor", SENHA_ADMIN), encoder);

        assertThat(usuarios.getUsuarios()).extracting(UserDetails::getUsername).containsExactly("gestor", "user");
        assertThat(usuarios.getCredenciaisDemonstracao()).containsExactly("user / user123");
        assertThatThrownBy(() -> autenticar(usuarios, "admin", "admin123")).isInstanceOf(BadCredentialsException.class);
    }

    @Test
    @DisplayName("dev com ADMIN_USERNAME=user: sobe sem o user de demonstração (não colide)")
    void devAdminChamadoUserNaoColide() {
        UsuariosIniciais usuarios = new UsuariosIniciais(comAdmin(ambiente("dev"), "user", SENHA_ADMIN), encoder);

        assertThat(usuarios.getUsuarios()).extracting(UserDetails::getUsername).containsExactly("user");
        assertThat(usuarios.getCredenciaisDemonstracao()).isEmpty();
    }

    @Test
    @DisplayName("dev com USER_USERNAME=admin e admin de demonstração: não sobe e explica a origem")
    void devUserChamadoAdminFalha() {
        assertThatThrownBy(() -> new UsuariosIniciais(comUser(ambiente("dev"), "Admin", SENHA_USER), encoder))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("admin de demonstração");
    }
}
