package com.babaai.gateway;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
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

@SpringBootTest(webEnvironment = RANDOM_PORT)
class GatewayRouteSmokeTest {

    private static WireMockServer coreServer;
    private static WireMockServer aiServer;

    @Autowired
    private ApplicationContext applicationContext;

    private WebTestClient webTestClient;

    @BeforeEach
    void setUpClient() {
        webTestClient = WebTestClient.bindToApplicationContext(applicationContext).build();
    }

    @BeforeAll
    static void startUpstreamStubs() {
        coreServer = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
        aiServer = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
        coreServer.start();
        aiServer.start();

        coreServer.stubFor(
                get(urlEqualTo("/api/v1/health"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody("{\"status\":\"ok\"}")));

        coreServer.stubFor(
                get(urlEqualTo("/.well-known/jwks.json"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody("{\"keys\":[]}")));

        coreServer.stubFor(
                get(urlEqualTo("/api/v1/preferences"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody("{\"allergens\":[]}")));

        coreServer.stubFor(
                get(urlEqualTo("/api/v1/recipe-imports/mine"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody("{\"items\":[],\"total\":0}")));

        aiServer.stubFor(
                get(urlEqualTo("/api/v1/ai/health"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody("{\"status\":\"ok\",\"service\":\"babaai-ai\"}")));
    }

    @AfterAll
    static void stopUpstreamStubs() {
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

    @Test
    void routesCoreHealthThroughGateway() {
        webTestClient
                .get()
                .uri("/api/v1/health")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.status")
                .isEqualTo("ok");
    }

    @Test
    void routesJwksThroughGateway() {
        webTestClient
                .get()
                .uri("/.well-known/jwks.json")
                .exchange()
                .expectStatus()
                .isOk()
                .expectHeader()
                .contentTypeCompatibleWith("application/json")
                .expectBody()
                .jsonPath("$.keys")
                .isArray();
    }

    @Test
    void routesAiHealthThroughGateway() {
        webTestClient
                .get()
                .uri("/api/v1/ai/health")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.service")
                .isEqualTo("babaai-ai");
    }

    @Test
    void routesPreferencesThroughGateway() {
        webTestClient
                .get()
                .uri("/api/v1/preferences")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.allergens")
                .isArray();
    }

    @Test
    void routesRecipeImportsThroughGateway() {
        webTestClient
                .get()
                .uri("/api/v1/recipe-imports/mine")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.total")
                .isEqualTo(0);
    }

    @Test
    void unknownRouteReturnsNotFound() {
        webTestClient
                .get()
                .uri("/api/v1/unknown-route")
                .exchange()
                .expectStatus()
                .isNotFound();
    }
}
