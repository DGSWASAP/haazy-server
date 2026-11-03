package com.haazy.org.backend.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.List;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SwaggerConfig {

    @Bean
    public GroupedOpenApi haazyGroupedOpenApi() {
        return GroupedOpenApi
                .builder()
                .group("haazy")
                .pathsToMatch("/**")
                .addOpenApiCustomizer(
                        openApi -> {
                            openApi.setInfo(
                                    new Info()
                                            .title("Haazy API")
                                            .description("Haazy 백엔드 API 문서")
                                            .version("1.0.0") // API 버전
                            );
                            Components components = openApi.getComponents();
                            if (components == null) {
                                components = new Components();
                                openApi.setComponents(components);
                            }
                            components.addSecuritySchemes(
                                    "bearerAuth",
                                    new SecurityScheme()
                                            .type(SecurityScheme.Type.HTTP)
                                            .scheme("bearer")
                                            .bearerFormat("JWT")
                            );
                            openApi.addSecurityItem(
                                    new SecurityRequirement().addList("bearerAuth")
                            );
                            for (String path : List.of("/api/errands/me", "/api/errands/me/history")) {
                                var pathItem = openApi.getPaths().get(path);
                                if (pathItem != null && pathItem.getGet() != null) {
                                    pathItem.getGet().setTags(List.of("마이페이지"));
                                }
                            }
                        }
                )
                .build();
    }
}
