package com.meryem.ecommerce.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI ecommerceOpenAPI(@Value("${app.version}") String version) {

        return new OpenAPI()
                .info(
                        new Info()
                                .title("E-Commerce Backend API")
                                .description(
                                        "REST API for accounts, catalog management, carts, checkout, and orders."
                                )
                                .version(version)
                );
    }
}