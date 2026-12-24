package org.elibanking.common.security;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

import java.util.List;

/**
 * Stops a service that would start with an unsafe secret ({@link SecretRules}). It runs before the service takes a request, reads an
 * event or runs a job.
 */
@AutoConfiguration
public class SecretCheckAutoConfiguration {

    @Bean
    SmartInitializingSingleton secretCheck(Environment environment) {
        return () -> {
            List<String> problems = SecretRules.problems(environment::getProperty, environment.acceptsProfiles(Profiles.of("prod")));
            if (!problems.isEmpty()) {
                throw new IllegalStateException("Unsafe secrets, so the service does not start: " + String.join("; ", problems)
                        + ". Run scripts/generate-secrets.sh, or make a value with: openssl rand -base64 48");
            }
        };
    }
}
