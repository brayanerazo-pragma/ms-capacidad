package com.example.resilient_api.application.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "technology-service.references.scheduling-enabled", havingValue = "true",
        matchIfMissing = true)
public class TechnologyReferenceSchedulingConfig { }
