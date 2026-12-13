package com.uti.fantasybaseball.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import jakarta.servlet.Filter;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class ProductionHttpConfigurationTest {
    private static final String SITE = "https://utifantasybaseball.com";
    private static final String ROSTER = "/api/v1/teams/01234567-0123-abcd-0123-0123456789ab/roster";
    private final ProductionHttpConfiguration configuration = new ProductionHttpConfiguration();
    private final Filter filter = configuration.productionHttpAccess(SITE, false, false, false).getFilter();

    @Test
    void fantasyPeriodsHaveAnIndependentReadAllowlist() throws Exception {
        var enabled = configuration.productionHttpAccess(SITE, false, false, true).getFilter();
        for (String path : List.of("/api/v1/fantasy-periods", "/api/v1/fantasy-period-leaders")) {
            assertThat(send("GET", path, SITE, null).response().getStatus()).isEqualTo(404);
            assertThat(send(enabled, "GET", path, SITE, null).reachedApplication()).isTrue();
            assertThat(send(enabled, "HEAD", path, null, null).reachedApplication()).isTrue();
            assertThat(send(enabled, "POST", path, null, null).response().getStatus()).isEqualTo(405);
            assertThat(send(enabled, "GET", path + "/", null, null).response().getStatus()).isEqualTo(404);
            assertThat(send(enabled, "GET", path, SITE + ".invalid", null).response().getStatus()).isEqualTo(403);
        }
        assertThat(send(enabled, "GET", "/api/v1/category-leaders", null, null).response().getStatus()).isEqualTo(404);
    }

    @Test
    void leaderActivationIsIndependentAndExact() throws Exception {
        String path = "/api/v1/category-leaders";
        var enabled = configuration.productionHttpAccess(SITE, false, true, false).getFilter();
        assertThat(send("GET", path, SITE, null).response().getStatus()).isEqualTo(404);
        assertThat(send(enabled, "GET", path, SITE, null).response()
            .getHeader("Access-Control-Allow-Origin")).isEqualTo(SITE);
        assertThat(send(enabled, "HEAD", path, null, null).reachedApplication()).isTrue();
        assertThat(send(enabled, "OPTIONS", path, SITE, "GET").response().getStatus()).isEqualTo(200);
        assertThat(send(enabled, "POST", path, null, null).response().getStatus()).isEqualTo(405);
        assertThat(send(enabled, "GET", path + "/", null, null).response().getStatus()).isEqualTo(404);
        assertThat(send(enabled, "GET", path, SITE + ".invalid", null).response().getStatus()).isEqualTo(403);
        assertThat(send(enabled, "GET", "/api/v1/player-stats/batting", null, null).response().getStatus()).isEqualTo(404);
    }

    @Test
    void statsActivationAllowsOnlyExactReadRoutesAndExistingCorsPolicy() throws Exception {
        var enabled = configuration.productionHttpAccess(SITE, true, false, false).getFilter();
        for (String path : List.of("/api/v1/player-stats/batting", "/api/v1/player-stats/pitching")) {
            assertThat(send("GET", path, null, null).response().getStatus()).isEqualTo(404);
            assertThat(send(enabled, "GET", path, SITE, null).response()
                .getHeader("Access-Control-Allow-Origin")).isEqualTo(SITE);
            assertThat(send(enabled, "HEAD", path, null, null).reachedApplication()).isTrue();
            assertThat(send(enabled, "GET", path, SITE + ".invalid", null).response().getStatus()).isEqualTo(403);
            assertThat(send(enabled, "OPTIONS", path, SITE, "HEAD").response().getStatus()).isEqualTo(200);
            assertThat(send(enabled, "POST", path, null, null).response().getStatus()).isEqualTo(405);
            assertThat(send(enabled, "GET", path + "/", null, null).response().getStatus()).isEqualTo(404);
        }
        for (String path : List.of("/api/v1/player-stats/import", "/actuator/health/database")) {
            assertThat(send(enabled, "GET", path, null, null).response().getStatus()).isEqualTo(404);
        }
    }

    @Test
    void onlyPublicReadRoutesAndAggregateHealthReachTheApplication() throws Exception {
        for (String path : List.of("/actuator/health", "/api/v1/leagues", "/api/v1/seasons", "/api/v1/teams", ROSTER)) {
            assertThat(send("GET", path, null, null).reachedApplication()).isTrue();
            assertThat(send("HEAD", path, null, null).reachedApplication()).isTrue();
            assertThat(send("POST", path, null, null).response().getStatus()).isEqualTo(405);
        }
        for (String path : List.of("/actuator", "/actuator/env", "/actuator/health/db", "/actuator/health/database",
                "/api/health", "/api/v1/players", "/api/v1/import-rosters", "/error", ROSTER + "/", ROSTER + "/extra")) {
            var result = send("GET", path, null, null);
            assertThat(result.reachedApplication()).isFalse();
            assertThat(result.response().getStatus()).isEqualTo(404);
        }
    }

    @Test
    void corsAllowsOnlyTheConfiguredSiteAndReadMethods() throws Exception {
        var allowed = send("GET", ROSTER, SITE, null);
        assertThat(allowed.reachedApplication()).isTrue();
        assertThat(allowed.response().getHeader("Access-Control-Allow-Origin")).isEqualTo(SITE);
        assertThat(allowed.response().getHeader("Access-Control-Allow-Credentials")).isNull();

        var preflight = send("OPTIONS", ROSTER, SITE, "GET");
        assertThat(preflight.response().getHeader("Access-Control-Allow-Methods")).isEqualTo("GET,HEAD");
        assertThat(preflight.reachedApplication()).isFalse();

        assertThat(send("GET", ROSTER, SITE + ".example.com", null).response().getStatus()).isEqualTo(403);
        assertThat(send("OPTIONS", ROSTER, SITE, "POST").response().getStatus()).isEqualTo(403);
        assertThat(send("GET", "/actuator/health", SITE, null)
            .response().getHeader("Access-Control-Allow-Origin")).isNull();
    }

    @Test
    void rejectsWildcardsAndOriginsWithPaths() {
        for (String origin : List.of("*", "http://localhost:4200", SITE + "/", SITE + "?q=a", "https://user@example.com")) {
            assertThatIllegalArgumentException().isThrownBy(() -> configuration.productionHttpAccess(origin, false, false, false));
        }
    }

    private Result send(String method, String path, String origin, String preflightMethod) throws Exception {
        return send(filter, method, path, origin, preflightMethod);
    }

    private Result send(Filter filter, String method, String path, String origin, String preflightMethod) throws Exception {
        var request = new MockHttpServletRequest(method, path);
        request.setScheme("https");
        request.setServerName("api.utifantasybaseball.com");
        request.setServerPort(443);
        if (origin != null) request.addHeader("Origin", origin);
        if (preflightMethod != null) request.addHeader("Access-Control-Request-Method", preflightMethod);
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        return new Result(response, chain.getRequest() != null);
    }

    private record Result(MockHttpServletResponse response, boolean reachedApplication) {}
}
