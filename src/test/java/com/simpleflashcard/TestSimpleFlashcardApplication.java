package com.simpleflashcard;

import org.springframework.boot.SpringApplication;

import dev.simpleflashcard.DevLoginConfig;

/**
 * Run the app locally without installing MongoDB: {@code mvn spring-boot:test-run}.
 * Starts MongoDB in Docker and enables the dev-only /dev/login route.
 */
public class TestSimpleFlashcardApplication {

    public static void main(String[] args) {
        SpringApplication.from(SimpleFlashcardApplication::main)
                .with(TestcontainersConfig.class, DevLoginConfig.class)
                .run(args);
    }
}
