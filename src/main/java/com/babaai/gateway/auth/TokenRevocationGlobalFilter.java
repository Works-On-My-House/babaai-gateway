package com.babaai.gateway.auth;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Rejects access tokens whose permissions were revoked since issuance, before they reach core/ai.
 *
 * <p>For each request carrying a bearer token: verify the signature (core JWKS), then if the
 * token's pv is below the user's denylist entry, short-circuit with 401 {@code token_stale} so the
 * client silently refreshes. Tokens that are absent or fail to decode are passed through untouched —
 * this filter only enforces *revocation*, not authentication (downstream still authorizes).
 * See ClickUp 869dqmbfp.
 */
@Component
public class TokenRevocationGlobalFilter implements GlobalFilter, Ordered {

    private static final String STALE_MARKER = "token_stale";

    private final ReactiveJwtDecoder jwtDecoder;
    private final RevocationRegistry revocationRegistry;

    public TokenRevocationGlobalFilter(
            ReactiveJwtDecoder jwtDecoder, RevocationRegistry revocationRegistry) {
        this.jwtDecoder = jwtDecoder;
        this.revocationRegistry = revocationRegistry;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String header = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith("Bearer ")) {
            return chain.filter(exchange);
        }
        String token = header.substring("Bearer ".length()).trim();
        return jwtDecoder.decode(token)
                .flatMap(jwt -> isStale(jwt) ? reject(exchange) : chain.filter(exchange))
                // Invalid/expired signature — not our concern here; downstream rejects it.
                .onErrorResume(ex -> chain.filter(exchange));
    }

    private boolean isStale(Jwt jwt) {
        String subject = jwt.getSubject();
        Object pvClaim = jwt.getClaim("pv");
        if (subject == null || !(pvClaim instanceof Number pv)) {
            return false;
        }
        try {
            return revocationRegistry.isStale(UUID.fromString(subject), pv.intValue());
        } catch (IllegalArgumentException ex) {
            return false; // non-UUID subject — leave it to downstream
        }
    }

    private Mono<Void> reject(ServerWebExchange exchange) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        response.getHeaders().add("X-Auth-Error", STALE_MARKER);
        byte[] body = ("{\"detail\":\"" + STALE_MARKER + "\"}").getBytes(StandardCharsets.UTF_8);
        DataBuffer buffer = response.bufferFactory().wrap(body);
        return response.writeWith(Mono.just(buffer));
    }

    @Override
    public int getOrder() {
        // Run before routing so a stale token never reaches the upstream service.
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
