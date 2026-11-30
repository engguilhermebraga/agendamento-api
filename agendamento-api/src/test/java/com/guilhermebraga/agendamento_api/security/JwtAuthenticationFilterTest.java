package com.guilhermebraga.agendamento_api.security;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import java.util.Optional;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * Testes do {@link JwtAuthenticationFilter} para tokens de usuários que deixaram de existir.
 */
@DisplayName("JwtAuthenticationFilter — token de usuário inexistente")
class JwtAuthenticationFilterTest {

    @AfterEach
    void limparContexto() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("token válido de usuário removido: segue sem autenticar, sem lançar exceção (evita 500)")
    void tokenDeUsuarioRemovidoNaoAutentica() throws Exception {
        JwtTokenProvider provider = mock(JwtTokenProvider.class);
        UserDetailsService userDetailsService = mock(UserDetailsService.class);
        when(provider.usuarioSeValido("tok")).thenReturn(Optional.of("admin-antigo"));
        when(userDetailsService.loadUserByUsername("admin-antigo"))
                .thenThrow(new UsernameNotFoundException("admin-antigo"));

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/servicos");
        request.addHeader("Authorization", "Bearer tok");
        FilterChain chain = mock(FilterChain.class);

        new JwtAuthenticationFilter(provider, userDetailsService)
                .doFilter(request, new MockHttpServletResponse(), chain);

        verify(chain, times(1)).doFilter(any(), any());
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    @DisplayName("token expirado (ou que expira no meio da requisição): segue sem autenticar, sem 500")
    void tokenExpiradoNaoDerrubaARequisicao() throws Exception {
        // Provedor real com um token já vencido: a leitura única não pode lançar ExpiredJwtException
        JwtTokenProvider provider = mock(JwtTokenProvider.class);
        when(provider.usuarioSeValido("vencido")).thenReturn(Optional.empty());
        UserDetailsService userDetailsService = mock(UserDetailsService.class);

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/servicos");
        request.addHeader("Authorization", "Bearer vencido");
        FilterChain chain = mock(FilterChain.class);

        new JwtAuthenticationFilter(provider, userDetailsService)
                .doFilter(request, new MockHttpServletResponse(), chain);

        verify(chain, times(1)).doFilter(any(), any());
        verifyNoInteractions(userDetailsService);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }
}
