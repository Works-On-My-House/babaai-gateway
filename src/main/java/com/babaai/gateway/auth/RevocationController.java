package com.babaai.gateway.auth;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/**
 * Internal endpoint core calls to push token-revocation events into the {@link RevocationRegistry}.
 *
 * <p>Authenticated by a short-lived RS256 <b>service token</b> core signs with its private key and
 * presents in {@code X-Service-Auth}; the gateway verifies it via core's JWKS (signature + expiry +
 * the {@code svc} marker claim). No shared secret is transmitted. Sits outside {@code /api/v1/**}, so
 * gateway routing never proxies it. See ClickUp 869dqmbfp.
 */
@RestController
@RequestMapping("/internal/auth")
public class RevocationController {

    public static final String SERVICE_AUTH_HEADER = "X-Service-Auth";
    private static final String SERVICE_CLAIM = "svc";

    private final RevocationRegistry revocationRegistry;
    private final ReactiveJwtDecoder jwtDecoder;

    public RevocationController(
            RevocationRegistry revocationRegistry, ReactiveJwtDecoder jwtDecoder) {
        this.revocationRegistry = revocationRegistry;
        this.jwtDecoder = jwtDecoder;
    }

    // Field names match core's snake_case wire format (same convention as core→ai calls).
    public record RevocationRequest(@JsonProperty("user_id") UUID userId, @JsonProperty("pv") int pv) {
    }

    @PostMapping("/revocations")
    public Mono<ResponseEntity<Void>> revoke(
            @RequestHeader(value = SERVICE_AUTH_HEADER, required = false) String serviceAuth,
            @RequestBody RevocationRequest request) {
        if (serviceAuth == null || serviceAuth.isBlank()) {
            return Mono.just(ResponseEntity.status(HttpStatus.UNAUTHORIZED).build());
        }
        return jwtDecoder.decode(serviceAuth)
                .flatMap(jwt -> {
                    if (!isServiceToken(jwt)) {
                        return Mono.just(ResponseEntity.status(HttpStatus.UNAUTHORIZED).<Void>build());
                    }
                    revocationRegistry.revoke(request.userId(), request.pv());
                    return Mono.just(ResponseEntity.accepted().<Void>build());
                })
                // Bad signature / expired / malformed token.
                .onErrorResume(ex -> Mono.just(ResponseEntity.status(HttpStatus.UNAUTHORIZED).build()));
    }

    private boolean isServiceToken(Jwt jwt) {
        return Boolean.TRUE.equals(jwt.getClaim(SERVICE_CLAIM));
    }
}
