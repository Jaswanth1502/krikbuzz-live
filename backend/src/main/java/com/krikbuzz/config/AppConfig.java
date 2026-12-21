package com.krikbuzz.config;

import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.web.config.EnableSpringDataWebSupport;

import java.time.Clock;

@Configuration
@ConfigurationPropertiesScan("com.krikbuzz")
@EnableSpringDataWebSupport(pageSerializationMode = EnableSpringDataWebSupport.PageSerializationMode.VIA_DTO)
public class AppConfig {

    /** Injected everywhere time matters so tests can control it. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
