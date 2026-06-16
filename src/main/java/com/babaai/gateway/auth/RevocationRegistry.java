package com.babaai.gateway.auth;

import com.babaai.gateway.config.GatewayAuthProperties;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * In-memory denylist of recently-revoked users, keyed by id → minimum acceptable
 * {@code permissions_version} (pv). A token is stale when its pv is below the recorded minimum.
 *
 * <p>Entries self-expire after the access-token TTL: once that window passes, no token carrying the
 * old pv can still be valid, so the entry is no longer needed. This keeps the map tiny (only users
 * revoked in the last ~15 min) with zero manual cleanup. See ClickUp 869dqmbfp.
 */
@Component
public class RevocationRegistry {

    private final Cache<UUID, Integer> revokedMinPv;

    public RevocationRegistry(GatewayAuthProperties properties) {
        this.revokedMinPv = Caffeine.newBuilder()
                .expireAfterWrite(properties.getAccessTokenTtl())
                .maximumSize(properties.getDenylistMaxSize())
                .build();
    }

    /**
     * Records that tokens for {@code userId} with {@code pv < permissionsVersion} are revoked.
     * Keeps the highest pv seen so out-of-order events never lower the bar.
     */
    public void revoke(UUID userId, int permissionsVersion) {
        revokedMinPv.asMap().merge(userId, permissionsVersion, Math::max);
    }

    /** True if a token presenting {@code tokenPv} for {@code userId} has been superseded. */
    public boolean isStale(UUID userId, int tokenPv) {
        Integer minAcceptable = revokedMinPv.getIfPresent(userId);
        return minAcceptable != null && tokenPv < minAcceptable;
    }
}
