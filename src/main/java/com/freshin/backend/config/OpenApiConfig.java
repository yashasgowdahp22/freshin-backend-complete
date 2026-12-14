package com.freshin.backend.config;

import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;

@Configuration
public class OpenApiConfig {

    private static final String BEARER_SCHEME_NAME = "bearerAuth";

    @Bean
    public OpenAPI freshInOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Fresh.in Marketplace REST API")
                        .version("1.0.0")
                        .description("Unified Spring Boot 4 / Java 21 REST API powering both the Fresh.in Customer Portal and Admin Portal.")
                        .contact(new Contact().name("Fresh.in Backend Team")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_SCHEME_NAME))
                .components(new Components().addSecuritySchemes(
                        BEARER_SCHEME_NAME,
                        new SecurityScheme()
                                .name(BEARER_SCHEME_NAME)
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("Provide the JWT obtained from /api/auth/login or /api/admin/auth/login")));
    }

    @Bean
    public GroupedOpenApi customerAndPublicApi() {
        return GroupedOpenApi.builder()
                .group("customer-and-public")
                .pathsToMatch("/api/**")
                .pathsToExclude("/api/admin/**")
                .build();
    }

    @Bean
    public GroupedOpenApi adminPortalApi() {
        return GroupedOpenApi.builder()
                .group("admin-portal")
                .pathsToMatch("/api/admin/**")
                .build();
    }
}
