package com.guilhermebraga.agendamento_api.security;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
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
        when(provider.validateToken("tok")).thenReturn(true);
        when(provider.getUsuarioFromToken("tok")).thenReturn("admin-antigo");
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
}
