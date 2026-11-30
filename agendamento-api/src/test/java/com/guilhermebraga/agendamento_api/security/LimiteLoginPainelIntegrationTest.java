package com.guilhermebraga.agendamento_api.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Limite de senhas erradas no login da equipe, com limites baixos só neste contexto. O painel e a
 * API dividem os contadores. Os contadores vivem enquanto o contexto existe: cada teste usa IPs
 * próprios, e as senhas erradas vão para usuários inexistentes (exceto no teste do limite por usuário).
 */
@SpringBootTest
@TestPropertySource(properties = {
        "agendamento.limite.painel.login-ip=3/15m",
        "agendamento.limite.painel.login-usuario=4/1h"
})
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Limite de tentativas no login do painel e da API")
class LimiteLoginPainelIntegrationTest {

    @Autowired private WebApplicationContext context;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private static RequestPostProcessor ip(String endereco) {
        return requisicao -> {
            requisicao.setRemoteAddr(endereco);
            return requisicao;
        };
    }

    private ResultActions painel(String endereco, String usuario, String senha) throws Exception {
        return mockMvc.perform(post("/web/login").with(csrf()).with(ip(endereco))
                .param("username", usuario).param("password", senha));
    }

    private ResultActions api(String endereco, String usuario, String senha) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login").with(ip(endereco)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + usuario + "\",\"senha\":\"" + senha + "\"}"));
    }

    @Test
    @DisplayName("painel: 3 senhas erradas no IP, a 4ª recebe 429 e a tela de login com o aviso, mesmo com a senha certa")
    void painelBloqueiaPorIp() throws Exception {
        for (int i = 0; i < 3; i++) {
            painel("10.2.0.1", "intruso-painel", "errada").andExpect(redirectedUrl("/web/login?error"));
        }
        painel("10.2.0.1", "admin", "admin123")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(forwardedUrl("/web/login"))
                .andExpect(request().attribute(LimiteLoginPainelFilter.ATRIBUTO_MENSAGEM,
                        "Muitas tentativas. Tente de novo em 15 minutos."))
                .andExpect(unauthenticated());

        painel("10.2.0.2", "admin", "admin123").andExpect(redirectedUrl("/dashboard")).andExpect(authenticated());
    }

    @Test
    @DisplayName("caminho com letra codificada (/web/%6Cogin) também conta: não dá para desviar do limite")
    void caminhoCodificadoTambemConta() throws Exception {
        for (int i = 0; i < 3; i++) {
            // URI pronta: sem ela o MockMvc codificaria o "%" de novo (%256C) e o firewall barraria com 400
            mockMvc.perform(post(URI.create("/web/%6Cogin")).with(csrf()).with(ip("10.2.5.1"))
                            .param("username", "intruso-codificado").param("password", "errada"))
                    .andExpect(redirectedUrl("/web/login?error")); // o login do Spring aceita este caminho
        }
        painel("10.2.5.1", "admin", "admin123").andExpect(status().isTooManyRequests());
        mockMvc.perform(post(URI.create("/web/%6Cogin")).with(csrf()).with(ip("10.2.5.1"))
                        .param("username", "admin").param("password", "admin123"))
                .andExpect(unauthenticated());
    }

    @Test
    @DisplayName("tela de login mostra o aviso de bloqueio que o filtro deixa na requisição")
    void telaMostraAviso() throws Exception {
        mockMvc.perform(get("/web/login").requestAttr(LimiteLoginPainelFilter.ATRIBUTO_MENSAGEM,
                        "Muitas tentativas. Tente de novo em 3 minutos."))
                .andExpect(content().string(containsString("Muitas tentativas. Tente de novo em 3 minutos.")));
        mockMvc.perform(get("/web/login"))
                .andExpect(content().string(not(containsString("Muitas tentativas"))));
    }

    @Test
    @DisplayName("API: 3 senhas erradas no IP (401), a 4ª recebe 429 em JSON com Retry-After, mesmo com a senha certa")
    void apiBloqueiaPorIp() throws Exception {
        for (int i = 0; i < 3; i++) {
            api("10.2.1.1", "intruso-api", "errada").andExpect(status().isUnauthorized());
        }
        api("10.2.1.1", "admin", "admin123")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.mensagem").value("Muitas tentativas. Tente de novo em 15 minutos."))
                .andExpect(jsonPath("$.token").doesNotExist());

        api("10.2.1.2", "admin", "admin123").andExpect(status().isOk()).andExpect(jsonPath("$.token").isNotEmpty());
    }

    @Test
    @DisplayName("painel e API dividem o contador: erros num bloqueiam o outro")
    void painelEApiDividemOContador() throws Exception {
        painel("10.2.2.1", "intruso-misto", "errada").andExpect(redirectedUrl("/web/login?error"));
        api("10.2.2.1", "intruso-misto", "errada").andExpect(status().isUnauthorized());
        painel("10.2.2.1", "intruso-misto", "errada").andExpect(redirectedUrl("/web/login?error"));
        api("10.2.2.1", "admin", "admin123").andExpect(status().isTooManyRequests());
        painel("10.2.2.1", "admin", "admin123").andExpect(status().isTooManyRequests());
    }

    @Test
    @DisplayName("login com a senha certa não conta, no painel nem na API")
    void loginCertoNaoConta() throws Exception {
        for (int i = 0; i < 3; i++) {
            painel("10.2.3.1", "admin", "admin123").andExpect(redirectedUrl("/dashboard"));
            api("10.2.3.1", "admin", "admin123").andExpect(status().isOk());
        }
    }

    @Test
    @DisplayName("4 senhas erradas no mesmo usuário, de IPs diferentes, bloqueiam o usuário para esses IPs; "
            + "de um IP limpo ainda entra; o log nunca mostra o usuário")
    void bloqueiaPorUsuario(CapturedOutput saida) throws Exception {
        for (int i = 0; i < 4; i++) {
            api("10.2.4." + i, "user", "errada").andExpect(status().isUnauthorized());
        }
        api("10.2.4.0", "user", "user123").andExpect(status().isTooManyRequests());
        painel("10.2.4.1", "user", "user123").andExpect(status().isTooManyRequests());

        api("10.2.4.50", "user", "user123").andExpect(status().isOk());

        assertThat(saida.getAll()).contains("login do painel e da API por usuário")
                .doesNotContain("para user");
    }
}
