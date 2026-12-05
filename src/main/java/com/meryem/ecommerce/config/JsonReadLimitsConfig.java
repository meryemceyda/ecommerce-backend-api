package com.meryem.ecommerce.config;


import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class JsonReadLimitsConfig {

    @Bean
    Jackson2ObjectMapperBuilderCustomizer jsonReadLimits() {
        return builder -> builder.postConfigurer(mapper -> mapper.getFactory().setStreamReadConstraints(
                mapper.getFactory().streamReadConstraints().rebuild()
                        .maxDocumentLength(128 * 1024L)
                        .maxStringLength(4096)
                        .build()));
    }
}
