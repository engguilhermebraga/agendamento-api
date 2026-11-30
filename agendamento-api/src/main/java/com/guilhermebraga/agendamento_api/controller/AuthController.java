package com.guilhermebraga.agendamento_api.controller;

import com.guilhermebraga.agendamento_api.dto.request.LoginRequest;
import com.guilhermebraga.agendamento_api.dto.response.LoginResponse;
import com.guilhermebraga.agendamento_api.exception.MuitasTentativasException;
import com.guilhermebraga.agendamento_api.security.JwtTokenProvider;
import com.guilhermebraga.agendamento_api.security.LimitesDoPainel;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.time.ZoneId;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final JwtTokenProvider jwtTokenProvider;
    private final LimitesDoPainel limites;

    /**
     * Login da API. Divide o limite de senhas erradas com o login do painel (mesmos usuários):
     * a tentativa conta antes de conferir a senha; bloqueado → 429 com {@code Retry-After}.
     */
    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        String ip = http.getRemoteAddr();
        limites.tentarLogin(ip, request.getEmail()).ifPresent(espera -> {
            throw new MuitasTentativasException(espera);
        });
        Authentication authentication = authenticationManager.authenticate(
            new UsernamePasswordAuthenticationToken(request.getEmail(), request.getSenha())
        );
        limites.loginAceito(ip, request.getEmail());

        String token = jwtTokenProvider.generateToken(authentication.getName());

        return ResponseEntity.ok(LoginResponse.builder()
            .token(token)
            .tipo("Bearer")
            .expiracao(LocalDateTime.ofInstant(
                jwtTokenProvider.getExpirationFromToken(token).toInstant(), ZoneId.systemDefault()))
            .build());
    }
}
