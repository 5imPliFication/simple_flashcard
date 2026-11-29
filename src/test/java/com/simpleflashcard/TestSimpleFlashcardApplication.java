package com.simpleflashcard;

import org.springframework.boot.SpringApplication;

import dev.simpleflashcard.DevLoginConfig;

/**
 * Run the app locally without installing MongoDB: {@code mvn spring-boot:test-run}.
 * Starts MongoDB in Docker and enables the dev-only /dev/login route.
 *
 * <p>With {@code DEV_ATLAS=true} it starts a local Atlas instead (MongoDB plus Atlas Search, a bigger image)
 * and turns on Atlas Search for Explore, so search behaves like production.
 */
public class TestSimpleFlashcardApplication {

    public static void main(String[] args) {
        boolean atlas = "true".equalsIgnoreCase(System.getenv("DEV_ATLAS"));
        if (atlas) {
            System.setProperty("app.search.atlas", "true");
        }
        SpringApplication.from(SimpleFlashcardApplication::main)
                .with(atlas ? AtlasTestcontainersConfig.class : TestcontainersConfig.class, DevLoginConfig.class)
                .run(args);
    }
}
