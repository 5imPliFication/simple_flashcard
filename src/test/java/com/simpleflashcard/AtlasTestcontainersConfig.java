package com.simpleflashcard;

import java.time.Duration;

import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.containers.wait.strategy.WaitAllStrategy;
import org.testcontainers.mongodb.MongoDBAtlasLocalContainer;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;

/** A local Atlas (MongoDB plus the Search engine), for testing the Atlas Search index for real. */
@TestConfiguration(proxyBeanMethods = false)
public class AtlasTestcontainersConfig {

    @Bean
    @ServiceConnection
    MongoDBAtlasLocalContainer atlas() {
        MongoDBAtlasLocalContainer atlas = new MongoDBAtlasLocalContainer("mongodb/mongodb-atlas-local:8.0");
        // A fresh container restarts mongod twice while it configures itself, but its health check already passes
        // after the first start. Connecting then fails with "interrupted at shutdown", so wait for the third start.
        atlas.waitingFor(new WaitAllStrategy()
                .withStrategy(Wait.forLogMessage(".*\"mongod startup complete\".*", 3))
                .withStrategy(Wait.forSuccessfulCommand("runner healthcheck"))
                .withStartupTimeout(Duration.ofMinutes(3)));
        return atlas;
    }
}
