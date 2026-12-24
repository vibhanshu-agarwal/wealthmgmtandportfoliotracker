package com.wealth;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cache.annotation.EnableCaching;

import com.wealth.infrastructure.TruststoreExtractor;

@SpringBootApplication
@EnableCaching
@ConfigurationPropertiesScan
public class PortfolioApplication {
    public static void main(String[] args) {
        TruststoreExtractor.extract("kafka-truststore.jks", "KAFKA_TRUSTSTORE_PATH");
        SpringApplication.run(PortfolioApplication.class, args);
    }
}
