package dev.ledgerflow.ratelimit;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.databind.json.JsonMapper;

/**
 * Three buckets: authentication endpoints per client IP (slows password guessing), money movements
 * per user, and AI explanations per user (each one costs model tokens). Responses carry the
 * standard RateLimit headers; rejected requests get 429 with Retry-After.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RateLimitProperties.class)
class RateLimitInterceptor implements HandlerInterceptor, WebMvcConfigurer {

    private final RateLimiter limiter;
    private final RateLimitProperties properties;
    private final JsonMapper json;

    RateLimitInterceptor(RateLimiter limiter, RateLimitProperties properties, JsonMapper json) {
        this.limiter = limiter;
        this.properties = properties;
        this.json = json;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/v1/**");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        if (!"POST".equals(request.getMethod())) {
            return true;
        }
        String path = request.getRequestURI();
        String key;
        int limit;
        if (path.equals("/api/v1/auth/login") || path.equals("/api/v1/auth/register")) {
            key = "auth:" + request.getRemoteAddr();
            limit = properties.authPerIp();
        } else if (path.equals("/api/v1/transfers") || path.endsWith("/deposits")) {
            key = "money:" + username();
            limit = properties.moneyPerUser();
        } else if (path.endsWith("/explain")) {
            key = "ai:" + username();
            limit = properties.aiPerUser();
        } else {
            return true;
        }
        RateLimiter.Decision decision = limiter.tryAcquire(key, limit, properties.window());
        response.setHeader("RateLimit-Limit", Integer.toString(decision.limit()));
        response.setHeader("RateLimit-Remaining", Long.toString(decision.remaining()));
        response.setHeader("RateLimit-Reset", Long.toString(Math.max(1, decision.resetIn().toSeconds())));
        if (decision.allowed()) {
            return true;
        }
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS,
                "too many requests, retry in %d s".formatted(Math.max(1, decision.resetIn().toSeconds())));
        problem.setType(java.net.URI.create("https://ledgerflow.dev/problems/rate_limited"));
        problem.setProperty("code", "rate_limited");
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader("Retry-After", Long.toString(Math.max(1, decision.resetIn().toSeconds())));
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter().write(json.writeValueAsString(problem));
        return false;
    }

    private static String username() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth == null ? "anonymous" : auth.getName();
    }
}
