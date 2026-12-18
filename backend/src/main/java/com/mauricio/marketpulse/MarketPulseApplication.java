package com.mauricio.marketpulse;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.util.StringUtils;

import java.util.List;

@EnableScheduling
@ConfigurationPropertiesScan
@SpringBootApplication
public class MarketPulseApplication {

    public static void main(String[] args) {
        for (String key : List.of("DATABASE_USERNAME", "DATABASE_PASSWORD")) {
            if (!StringUtils.hasText(System.getenv(key))) {
                throw new IllegalStateException("Required environment variable is missing or blank: " + key);
            }
        }
        SpringApplication.run(MarketPulseApplication.class, args);
    }
}
