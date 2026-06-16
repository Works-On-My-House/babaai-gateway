package com.babaai.gateway.auth;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.util.Date;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * End-to-end verification of instant permission revocation at the gateway (ClickUp 869dqmbfp):
 * a stale-pv token is rejected near-instantly while a freshly-refreshed token passes, and
 * unaffected users / malformed tokens are untouched.
 *
 * <p>Core is stubbed with WireMock serving a JWKS for a locally-generated RSA key, so the test mints
 * its own signed access tokens with arbitrary {@code pv} claims.
 */
@SpringBootTest(webEnvironment = RANDOM_PORT)
class TokenRevocationIntegrationTest {

    private static final String KEY_ID = "test-key";

    private static WireMockServer coreServer;
    private static WireMockServer aiServer;
    private static KeyPair keyPair;

    @Autowired
    private ApplicationContext applicationContext;

    private WebTestClient webTestClient;

    @BeforeEach
    void setUpClient() {
        webTestClient = WebTestClient.bindToApplicationContext(applicationContext).build();
    }

    @BeforeAll
    static void startStubs() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keyPair = generator.generateKeyPair();

        RSAKey publicJwk = new RSAKey.Builder((RSAPublicKey) keyPair.getPublic())
                .keyID(KEY_ID)
                .algorithm(JWSAlgorithm.RS256)
                .build();
        String jwksJson = new JWKSet(publicJwk).toString();

        coreServer = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
        aiServer = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
        coreServer.start();
        aiServer.start();

        coreServer.stubFor(get(urlEqualTo("/.well-known/jwks.json"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(jwksJson)));

        // The protected upstream we route a verified request to.
        aiServer.stubFor(get(urlEqualTo("/api/v1/ai/health"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"status\":\"ok\",\"service\":\"babaai-ai\"}")));
    }

    @AfterAll
    static void stopStubs() {
        if (coreServer != null) {
            coreServer.stop();
        }
        if (aiServer != null) {
            aiServer.stop();
        }
    }

    @DynamicPropertySource
    static void configureGateway(DynamicPropertyRegistry registry) {
        registry.add("CORE_HOST", () -> "localhost");
        registry.add("CORE_PORT", () -> String.valueOf(coreServer.port()));
        registry.add("AI_HOST", () -> "localhost");
        registry.add("AI_PORT", () -> String.valueOf(aiServer.port()));
        registry.add("CORS_ORIGINS", () -> "http://localhost:5173");
    }

    private String mintToken(UUID userId, int pv) throws Exception {
        Date now = new Date();
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY_ID).build(),
                new JWTClaimsSet.Builder()
                        .subject(userId.toString())
                        .claim("pv", pv)
                        .issueTime(now)
                        .expirationTime(new Date(now.getTime() + 3_600_000))
                        .build());
        jwt.sign(new RSASSASigner((RSAPrivateKey) keyPair.getPrivate()));
        return jwt.serialize();
    }

    /** A short-lived service token signed by "core" (the test key), carrying the {@code svc} marker. */
    private String mintServiceToken() throws Exception {
        Date now = new Date();
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY_ID).build(),
                new JWTClaimsSet.Builder()
                        .subject("babaai-core")
                        .claim("svc", true)
                        .issueTime(now)
                        .expirationTime(new Date(now.getTime() + 60_000))
                        .build());
        jwt.sign(new RSASSASigner((RSAPrivateKey) keyPair.getPrivate()));
        return jwt.serialize();
    }

    private void pushRevocation(UUID userId, int pv) throws Exception {
        webTestClient.post()
                .uri("/internal/auth/revocations")
                .header("X-Service-Auth", mintServiceToken())
                .bodyValue(Map.of("user_id", userId.toString(), "pv", pv))
                .exchange()
                .expectStatus()
                .isAccepted();
    }

    private WebTestClient.ResponseSpec callProtected(String token) {
        return webTestClient.get()
                .uri("/api/v1/ai/health")
                .header("Authorization", "Bearer " + token)
                .exchange();
    }

    @Test
    void validTokenRoutesThrough() throws Exception {
        callProtected(mintToken(UUID.randomUUID(), 1)).expectStatus().isOk();
    }

    @Test
    void staleTokenRejectedAfterRevocation() throws Exception {
        UUID userId = UUID.randomUUID();
        String token = mintToken(userId, 1);
        callProtected(token).expectStatus().isOk();

        pushRevocation(userId, 2); // bump: tokens with pv < 2 are now stale

        callProtected(token)
                .expectStatus()
                .isUnauthorized()
                .expectHeader()
                .valueEquals("X-Auth-Error", "token_stale");
    }

    @Test
    void refreshedTokenPassesAfterRevocation() throws Exception {
        UUID userId = UUID.randomUUID();
        pushRevocation(userId, 2);

        // A freshly refreshed token carries the new pv and must be admitted.
        callProtected(mintToken(userId, 2)).expectStatus().isOk();
    }

    @Test
    void unaffectedUserIsNotBlocked() throws Exception {
        pushRevocation(UUID.randomUUID(), 5); // revoke some other user

        callProtected(mintToken(UUID.randomUUID(), 1)).expectStatus().isOk();
    }

    @Test
    void malformedTokenPassesThroughToDownstream() {
        // The filter enforces revocation only; it must not block undecodable tokens (downstream's job).
        callProtected("not-a-real-jwt").expectStatus().isOk();
    }

    @Test
    void revocationEndpointRejectsMissingServiceToken() {
        webTestClient.post()
                .uri("/internal/auth/revocations")
                .bodyValue(Map.of("user_id", UUID.randomUUID().toString(), "pv", 2))
                .exchange()
                .expectStatus()
                .isUnauthorized();
    }

    @Test
    void revocationEndpointRejectsNonServiceToken() throws Exception {
        // A valid USER token (no svc claim) must not authorize an internal revocation.
        webTestClient.post()
                .uri("/internal/auth/revocations")
                .header("X-Service-Auth", mintToken(UUID.randomUUID(), 1))
                .bodyValue(Map.of("user_id", UUID.randomUUID().toString(), "pv", 2))
                .exchange()
                .expectStatus()
                .isUnauthorized();
    }
}
