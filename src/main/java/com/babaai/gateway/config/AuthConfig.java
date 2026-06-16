package com.babaai.gateway.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;

/**
 * Verifies access-token signatures (RS256) against core's JWKS. The decoder caches the key set and
 * tracks rotation; it also enforces {@code exp}. Used only inside the revocation filter — there is
 * no full Spring Security filter chain on the gateway. See ClickUp 869dqmbfp.
 */
@Configuration
public class AuthConfig {

    @Bean
    public ReactiveJwtDecoder reactiveJwtDecoder(GatewayAuthProperties properties) {
        return NimbusReactiveJwtDecoder.withJwkSetUri(properties.getJwksUri()).build();
    }
}
