package com.example.resilient_api;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class ApplicationPortTest {
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer());

    @Test
    void usesDefaultPortAndAllowsOverride() {
        contextRunner.run(context -> assertThat(context.getEnvironment().getProperty("server.port"))
                .isEqualTo("8082"));
        contextRunner.withPropertyValues("SERVER_PORT=8090")
                .run(context -> assertThat(context.getEnvironment().getProperty("server.port"))
                        .isEqualTo("8090"));
    }
}
