package com.babaai.gateway.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Config for edge token-revocation enforcement (ClickUp 869dqmbfp).
 *
 * @see com.babaai.gateway.auth.RevocationRegistry
 */
@ConfigurationProperties(prefix = "babaai.gateway.auth")
public class GatewayAuthProperties {

    /** Core JWKS endpoint used to verify access-token (and service-token) signatures. */
    private String jwksUri;

    /**
     * Access-token lifetime. Doubles as the denylist entry TTL: after this window no token with a
     * stale pv can physically exist, so the entry can self-expire.
     */
    private Duration accessTokenTtl = Duration.ofMinutes(15);

    /** Upper bound on tracked recently-revoked users (memory guard). */
    private long denylistMaxSize = 100_000;

    public String getJwksUri() {
        return jwksUri;
    }

    public void setJwksUri(String jwksUri) {
        this.jwksUri = jwksUri;
    }

    public Duration getAccessTokenTtl() {
        return accessTokenTtl;
    }

    public void setAccessTokenTtl(Duration accessTokenTtl) {
        this.accessTokenTtl = accessTokenTtl;
    }

    public long getDenylistMaxSize() {
        return denylistMaxSize;
    }

    public void setDenylistMaxSize(long denylistMaxSize) {
        this.denylistMaxSize = denylistMaxSize;
    }
}
