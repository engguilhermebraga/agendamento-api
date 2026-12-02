package com.guilhermebraga.agendamento_api.config;

import com.guilhermebraga.agendamento_api.security.ErroJsonDaApi;
import com.guilhermebraga.agendamento_api.security.JwtAuthenticationFilter;
import com.guilhermebraga.agendamento_api.security.LimiteLoginPainelFilter;
import com.guilhermebraga.agendamento_api.security.LimitesDoPainel;
import com.guilhermebraga.agendamento_api.security.TrocaDeDonoDaSessao;
import com.guilhermebraga.agendamento_api.security.UsuariosIniciais;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpMethod;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;

import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestHandler;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;


/**
 * Configuração central de segurança da aplicação, em duas cadeias de filtros.
 *
 * <h2>1. API REST ({@code /api/**}) — {@link #apiFilterChain}</h2>
 * <ul>
 *   <li>Só JWT Bearer: sem sessão HTTP e sem form login. O cookie de sessão do painel
 *       <b>não</b> autentica a API.</li>
 *   <li>CSRF desligado: sem cookie de autenticação, um site de terceiros não consegue
 *       agir em nome do usuário (o token precisa ir no header {@code Authorization}).</li>
 *   <li>Sem token ou com token inválido → 401; sem o papel exigido → 403. Os dois no JSON
 *       de erro da API ({@link ErroJsonDaApi}).</li>
 *   <li>GET → ROLE_USER ou ROLE_ADMIN; POST/PUT/PATCH/DELETE → apenas ROLE_ADMIN.</li>
 * </ul>
 *
 * <h2>2. Painel e portal (todo o resto) — {@link #webFilterChain}</h2>
 * <ul>
 *   <li>Sessão com form login ({@code /web/login}) para o painel ({@code /dashboard/**}, {@code /web/**}),
 *       com limite de tentativas ({@link LimiteLoginPainelFilter}).</li>
 *   <li>CSRF ligado: os formulários Thymeleaf com {@code th:action} recebem o campo
 *       {@code _csrf} automaticamente; POST sem o token → 403. O token é trocado quando a
 *       sessão muda de dono: no painel pelo {@code formLogin}; no portal, que entra pelo
 *       controller, pela {@link TrocaDeDonoDaSessao}.</li>
 *   <li>Públicos: portal do cliente (sessão própria, também com CSRF), Swagger UI,
 *       recursos estáticos e páginas de erro.</li>
 *   <li>Console H2 liberado (e fora do CSRF) só no perfil {@code dev}.</li>
 * </ul>
 *
 * @author Guilherme Braga
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    /** Mesmo critério do {@code H2ConsoleConfig}: perfil dev e spring.h2.console.enabled=true. */
    private static final Profiles PERFIL_H2_CONSOLE = Profiles.of("dev");
    private static final String URL_LOGIN_PAINEL = "/web/login";

    static boolean consoleH2Ativo(Environment environment) {
        return environment.acceptsProfiles(PERFIL_H2_CONSOLE)
                && environment.getProperty("spring.h2.console.enabled", Boolean.class, false);
    }

    @Bean
    @Order(1)
    public SecurityFilterChain apiFilterChain(HttpSecurity http,
                                              JwtAuthenticationFilter jwtFilter,
                                              ErroJsonDaApi erroJsonDaApi,
                                              @Qualifier("corsConfigurationSource")
                                              CorsConfigurationSource corsConfigurationSource) throws Exception {
        http
            .securityMatcher("/api/**")
            // Sem sessão nem cookie de autenticação: CSRF não se aplica (ver Javadoc da classe)
            .csrf(csrf -> csrf.disable())
            .cors(cors -> cors.configurationSource(corsConfigurationSource))
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            // Não lê nem grava o SecurityContext na sessão HTTP: só o JWT da requisição autentica
            .securityContext(context -> context
                .securityContextRepository(new RequestAttributeSecurityContextRepository()))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/api/v1/auth/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/**").hasAnyRole("USER", "ADMIN")
                .requestMatchers("/api/v1/**").hasRole("ADMIN")
                .anyRequest().authenticated()
            )
            .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
            // 401 e 403 direto na resposta, no JSON de erro da API
            // (sem redirecionar para o login nem passar pela página /error)
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint(erroJsonDaApi)
                .accessDeniedHandler(erroJsonDaApi));

        return http.build();
    }

    @Bean
    @Order(2)
    public SecurityFilterChain webFilterChain(HttpSecurity http, Environment environment,
                                              LimitesDoPainel limitesDoPainel,
                                              CsrfTokenRepository csrfTokenRepository,
                                              CsrfTokenRequestHandler csrfTokenRequestHandler) throws Exception {
        boolean h2Console = consoleH2Ativo(environment);

        http
            .csrf(csrf -> {
                // Os mesmos objetos que a TrocaDeDonoDaSessao usa para renovar o token no portal
                csrf.csrfTokenRepository(csrfTokenRepository)
                    .csrfTokenRequestHandler(csrfTokenRequestHandler);
                if (h2Console) {
                    // O console H2 não envia o token CSRF nos formulários dele
                    csrf.ignoringRequestMatchers("/h2-console/**");
                }
            })
            .headers(headers -> headers
                .frameOptions(frame -> frame.sameOrigin()))
            .exceptionHandling(ex -> ex.accessDeniedHandler(SecurityConfig::tratarAcessoNegado))
            .authorizeHttpRequests(auth -> {
                // Páginas de erro (inclui o despacho interno para /error após um sendError)
                auth.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll();
                auth.requestMatchers("/error").permitAll();

                // --- Login e recursos estáticos ---
                auth.requestMatchers("/web/login", "/css/**", "/js/**", "/images/**", "/static/**", "/favicon.ico").permitAll();

                // --- Swagger UI e OpenAPI ---
                auth.requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/api-docs/**", "/v3/api-docs/**").permitAll();

                // --- H2 Console (só no perfil dev) ---
                if (h2Console) {
                    auth.requestMatchers("/h2-console/**").permitAll();
                }

                // --- Portal do cliente (sessão própria) ---
                auth.requestMatchers("/portal/**").permitAll();

                // --- Painel admin protegido ---
                auth.requestMatchers("/dashboard/**", "/web/**").hasRole("ADMIN");

                auth.anyRequest().authenticated();
            })
            // Limite de senhas erradas: depois do CSRF, antes de conferir a senha
            .addFilterBefore(new LimiteLoginPainelFilter(limitesDoPainel, URL_LOGIN_PAINEL),
                UsernamePasswordAuthenticationFilter.class)
            .formLogin(form -> form
                .loginPage(URL_LOGIN_PAINEL)
                .successHandler(LimiteLoginPainelFilter.aoEntrar(limitesDoPainel, "/dashboard"))
                .permitAll())
            .logout(logout -> logout
                .logoutUrl("/web/logout")
                .logoutSuccessUrl("/web/login?logout"));

        return http.build();
    }

    /**
     * Token CSRF ausente ou vencido (sessão expirada, logout em outra aba, login trocou a sessão):
     * volta para o login do painel ou para o portal com um aviso, em vez da página 403.
     * Os demais casos de acesso negado (ex.: falta de papel) continuam com 403.
     */
    static void tratarAcessoNegado(HttpServletRequest request, HttpServletResponse response,
                                   AccessDeniedException ex) throws IOException, ServletException {
        if (ex instanceof CsrfException) {
            boolean portal = request.getRequestURI().startsWith(request.getContextPath() + "/portal");
            response.sendRedirect(request.getContextPath()
                    + (portal ? "/portal?sessaoExpirada" : "/web/login?expirada"));
            return;
        }
        ACESSO_NEGADO_PADRAO.handle(request, response, ex);
    }

    private static final AccessDeniedHandler ACESSO_NEGADO_PADRAO = new AccessDeniedHandlerImpl();

    /**
     * Onde fica o token CSRF da cadeia web: na sessão HTTP (o mesmo padrão do Spring Security).
     * É bean para que a cadeia e a {@link TrocaDeDonoDaSessao} usem o mesmo repositório.
     */
    @Bean
    public CsrfTokenRepository csrfTokenRepository() {
        return new HttpSessionCsrfTokenRepository();
    }

    /**
     * Como o token vai para a página e é lido do formulário: mascarado a cada página contra BREACH
     * (o mesmo padrão do Spring Security). Compartilhado com a {@link TrocaDeDonoDaSessao}.
     */
    @Bean
    public CsrfTokenRequestHandler csrfTokenRequestHandler() {
        return new XorCsrfTokenRequestAttributeHandler();
    }

    /**
     * O {@link JwtAuthenticationFilter} é um {@code @Component} e, por ser um {@code Filter},
     * o Spring Boot o registraria também como filtro global do servlet, rodando fora da
     * cadeia da API. Ele deve rodar só dentro do {@link #apiFilterChain}.
     */
    @Bean
    public FilterRegistrationBean<JwtAuthenticationFilter> jwtFilterRegistration(JwtAuthenticationFilter jwtFilter) {
        FilterRegistrationBean<JwtAuthenticationFilter> registration = new FilterRegistrationBean<>(jwtFilter);
        registration.setEnabled(false);
        return registration;
    }

    /**
     * Usuários em memória, com as credenciais vindas de variáveis de ambiente
     * (ADMIN_USERNAME/ADMIN_PASSWORD e, opcionalmente, USER_USERNAME/USER_PASSWORD).
     * Ver {@link UsuariosIniciais}.
     */
    @Bean
    public UserDetailsService userDetailsService(UsuariosIniciais usuariosIniciais) {
        return new InMemoryUserDetailsManager(usuariosIniciais.getUsuarios());
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        AuthenticationManager manager = config.getAuthenticationManager();
        if (manager == null) {
            throw new IllegalStateException("No AuthenticationManager configured");
        }
        return manager;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * CORS da API: as origens liberadas vêm de {@code app.cors.allowed-origins}
     * (variável {@code CORS_ALLOWED_ORIGINS}, lista separada por vírgula).
     * Vazia (padrão no prod): nenhuma origem externa é liberada. Ver {@link #origensPermitidas}.
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${app.cors.allowed-origins:}") String origens) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(origensPermitidas(origens));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    /**
     * Converte a lista separada por vírgula em origens exatas (sem espaços e sem itens vazios).
     * Vazia ou em branco: lista vazia, ou seja, nenhuma origem externa liberada.
     * <p>
     * Curinga ({@code *}) é recusado na inicialização: com credenciais liberadas, ele deixaria
     * qualquer site chamar a API em nome do usuário (e o Spring só falharia na hora da requisição).
     */
    static List<String> origensPermitidas(String valor) {
        if (valor == null || valor.isBlank()) {
            return List.of();
        }
        List<String> origens = Arrays.stream(valor.split(","))
                .map(String::trim)
                .filter(origem -> !origem.isEmpty())
                .toList();
        if (origens.stream().anyMatch(origem -> origem.contains("*"))) {
            throw new IllegalStateException("CORS_ALLOWED_ORIGINS (app.cors.allowed-origins) não aceita '*': "
                    + "informe as origens exatas separadas por vírgula, ex.: https://app.suaclinica.com.br");
        }
        return origens;
    }
}
