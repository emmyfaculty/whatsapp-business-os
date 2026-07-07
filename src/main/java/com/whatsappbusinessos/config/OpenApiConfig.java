package com.whatsappbusinessos.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * OpenAPI 3.0 (Swagger) configuration.
 *
 * Access at: /swagger-ui.html  (development)
 * Raw spec:  /api-docs
 *
 * All endpoints are documented via @Operation, @ApiResponse, @Parameter
 * annotations on controller methods.
 */
@Configuration
public class OpenApiConfig {

    private static final String JWT_SCHEME_NAME = "bearerAuth";

    @Value("${server.port:8080}")
    private int serverPort;

    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI()
                .info(apiInfo())
                .servers(serverList())
                .addSecurityItem(new SecurityRequirement().addList(JWT_SCHEME_NAME))
                .components(new Components()
                        .addSecuritySchemes(JWT_SCHEME_NAME, jwtSecurityScheme()));
    }

    private Info apiInfo() {
        return new Info()
                .title("WhatsApp Business OS — API")
                .description("""
                        ## WhatsApp Business OS
                        
                        SaaS platform enabling Nigerian SMEs to manage customer communications,
                        sales pipelines, and business automation entirely through WhatsApp.
                        
                        ### Authentication
                        - Register → Login → receive `accessToken` + `refreshToken`
                        - Pass `Authorization: Bearer <accessToken>` on every protected request
                        - Access tokens expire in **15 minutes**; use `/auth/refresh` to renew silently
                        
                        ### Multi-Tenancy
                        - All data is organisation-scoped
                        - Cross-tenant access returns `403 CROSS_TENANT_ACCESS`
                        
                        ### Rate Limits
                        - Authenticated: 1,000 requests/minute per user
                        - Unauthenticated: 100 requests/minute per IP
                        """)
                .version("1.0.0")
                .contact(new Contact()
                        .name("WhatsApp Business OS Team")
                        .email("dev@whatsappbusinessos.com"))
                .license(new License()
                        .name("Proprietary")
                        .url("https://whatsappbusinessos.com"));
    }

    private List<Server> serverList() {
        return List.of(
                new Server().url("http://localhost:" + serverPort).description("Local Development"),
                new Server().url("https://api-staging.whatsappbusinessos.com").description("Staging"),
                new Server().url("https://api.whatsappbusinessos.com").description("Production")
        );
    }

    private SecurityScheme jwtSecurityScheme() {
        return new SecurityScheme()
                .type(SecurityScheme.Type.HTTP)
                .scheme("bearer")
                .bearerFormat("JWT")
                .description("Paste your JWT access token here. Obtain it from POST /api/v1/auth/login");
    }
}
