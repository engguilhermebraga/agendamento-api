package com.guilhermebraga.agendamento_api.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configuração do SpringDoc OpenAPI para geração automática de documentação Swagger.
 * <p>
 * Define metadados, contato, licença e o esquema de autenticação JWT que aparecem no Swagger UI.
 * <p>
 * Não declara servidores: o springdoc usa o endereço da própria requisição, então o "Try it out"
 * chama o mesmo servidor que mostrou a página (local, homologação ou produção), sem URL fixa no
 * código. Atrás de proxy (ex.: o Caddy do {@code docker-compose.prod.yml}), o endereço público com
 * {@code https} depende de {@code SERVER_FORWARD_HEADERS_STRATEGY=native}, que faz o Tomcat aceitar
 * o {@code X-Forwarded-Proto}/{@code X-Forwarded-Host} vindo do proxy.
 * <p>
 * Acesso: http://localhost:8081/swagger-ui.html
 * JSON: http://localhost:8081/api-docs (springdoc.api-docs.path)
 */
@Configuration
public class OpenApiConfig {

    private static final String ESQUEMA_JWT = "bearerAuth";

    /**
     * Configura os metadados da API (título, descrição, versão, contato, licença) e o esquema JWT.
     * 
     * @return Objeto OpenAPI com as configurações
     */
    @Bean
    public OpenAPI customOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("API de Agendamento de Serviços")
                        .description("API REST para gestão de agendamentos de serviços com aplicação de " +
                                "arquitetura em camadas, padrões de projeto e documentação OpenAPI. " +
                                "Trabalho de Conclusão de Curso (TCC) — Engenharia de Software, UNDB.")
                        .version("1.0.0")
                        // Sem e-mail: o repositório é público; o contato é pelo GitHub
                        .contact(new Contact()
                                .name("Guilherme Braga")
                                .url("https://github.com/engguilhermebraga/agendamento-api"))
                        .license(new License()
                                .name("MIT License")
                                .url("https://opensource.org/licenses/MIT")))
                // A API só aceita JWT (sem sessão): o botão "Authorize" do Swagger UI recebe o token
                // devolvido por POST /api/v1/auth/login
                .components(new Components().addSecuritySchemes(ESQUEMA_JWT, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                        .description("Token obtido em POST /api/v1/auth/login")))
                .addSecurityItem(new SecurityRequirement().addList(ESQUEMA_JWT));
    }
}
