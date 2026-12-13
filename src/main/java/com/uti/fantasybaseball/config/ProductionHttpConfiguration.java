package com.uti.fantasybaseball.config;

import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.filter.CorsFilter;

@Configuration(proxyBeanMethods = false)
@Profile("production")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class ProductionHttpConfiguration {
    private static final String HEALTH = "/actuator/health";
    private static final String CATEGORY_LEADERS = "/api/v1/category-leaders";
    private static final Set<String> FANTASY_PERIODS = Set.of("/api/v1/fantasy-periods", "/api/v1/fantasy-period-leaders");
    private static final Set<String> PUBLIC_COLLECTIONS = Set.of(
        "/api/v1/leagues", "/api/v1/seasons", "/api/v1/teams");
    private static final Set<String> PLAYER_STATS = Set.of(
        "/api/v1/player-stats/batting", "/api/v1/player-stats/pitching");
    private static final Pattern TEAM_ROSTER = Pattern.compile(
        "/api/v1/teams/[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}/roster");

    @Bean
    FilterRegistrationBean<Filter> productionHttpAccess(
            @Value("${uti.cors.allowed-origin}") String allowedOrigin,
            @Value("${uti.http.public-player-stats:false}") boolean publicPlayerStats,
            @Value("${uti.http.public-category-leaders:false}") boolean publicCategoryLeaders,
            @Value("${uti.http.public-fantasy-period-leaders:false}") boolean publicFantasyPeriodLeaders) {
        URI origin = URI.create(allowedOrigin);
        if (!"https".equals(origin.getScheme()) || origin.getHost() == null || origin.getRawUserInfo() != null
                || !origin.getRawPath().isEmpty() || origin.getRawQuery() != null || origin.getRawFragment() != null) {
            throw new IllegalArgumentException("PUBLIC_FRONTEND_ORIGIN must be a single HTTPS origin");
        }

        var cors = new CorsConfiguration();
        cors.setAllowedOrigins(List.of(allowedOrigin));
        cors.setAllowedMethods(List.of("GET", "HEAD"));
        cors.setAllowedHeaders(List.of("Accept"));
        cors.setAllowCredentials(false);
        cors.setMaxAge(600L);
        var corsFilter = new CorsFilter(request ->
            publicApi(request.getRequestURI(), publicPlayerStats, publicCategoryLeaders, publicFantasyPeriodLeaders) ? cors : null);

        Filter filter = (request, response, chain) -> {
            var httpRequest = (HttpServletRequest) request;
            var httpResponse = (HttpServletResponse) response;
            String path = httpRequest.getRequestURI();
            String method = httpRequest.getMethod();
            boolean api = publicApi(path, publicPlayerStats, publicCategoryLeaders, publicFantasyPeriodLeaders);
            if (!api && !HEALTH.equals(path)) {
                httpResponse.setStatus(HttpServletResponse.SC_NOT_FOUND);
                return;
            }
            if (!"GET".equals(method) && !"HEAD".equals(method) && !(api && CorsUtils.isPreFlightRequest(httpRequest))) {
                httpResponse.setHeader("Allow", api ? "GET, HEAD, OPTIONS" : "GET, HEAD");
                httpResponse.setStatus(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
                return;
            }
            corsFilter.doFilter(request, response, chain);
        };

        var registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    private static boolean publicApi(String path, boolean publicPlayerStats, boolean publicCategoryLeaders,
                                     boolean publicFantasyPeriodLeaders) {
        return PUBLIC_COLLECTIONS.contains(path) || TEAM_ROSTER.matcher(path).matches()
            || (publicPlayerStats && PLAYER_STATS.contains(path))
            || (publicCategoryLeaders && CATEGORY_LEADERS.equals(path))
            || (publicFantasyPeriodLeaders && FANTASY_PERIODS.contains(path));
    }
}
