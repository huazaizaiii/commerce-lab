package lab.ecommerce.platform;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
public class Platform implements WebMvcConfigurer, HandlerInterceptor {
    public interface Sessions { String resolve(String token); }
    private final ObjectProvider<Sessions> sessions;
    private final String admin;
    private final String service;
    private final Peers peers;

    public Platform(Environment env, ObjectProvider<Sessions> sessions) {
        this.sessions = sessions;
        admin = env.getProperty("commerce.admin.key", "");
        service = env.getProperty("commerce.service.key", "");
        peers = new Peers(env);
    }

    @Bean Peers peers() { return peers; }
    @Bean Errors commerceErrors() { return new Errors(); }

    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/v2/**");
    }

    private void authenticate(String expected, String supplied) {
        if (expected.length() < 32 || admin.equals(service) || supplied == null ||
                !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), supplied.getBytes(StandardCharsets.UTF_8)))
            throw Checks.unauthorized();
    }

    @Override public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) {
        String route = String.valueOf(req.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
        res.setHeader("Cache-Control", "no-store");
        if (route.startsWith("/v2/shop/") || route.startsWith("/v2/auth/")) return true;
        if (route.startsWith("/v2/admin/")) authenticate(admin, req.getHeader("X-Admin-Key"));
        else if (route.startsWith("/v2/internal/")) authenticate(service, req.getHeader("X-Service-Key"));
        else if (route.startsWith("/v2/me/")) {
            String auth = req.getHeader("Authorization");
            if (auth == null || !auth.matches("Bearer [a-f0-9]{64}")) throw Checks.unauthorized();
            String token = auth.substring(7);
            Sessions local = sessions.getIfAvailable();
            String buyer = local == null ? peers.post(Peers.Service.CUSTOMER, "sessions/resolve",
                    Map.of("token", token), Contracts.Principal.class).customerId() : local.resolve(token);
            if (buyer == null) throw Checks.unauthorized();
            req.setAttribute("buyer", buyer);
        } else throw Checks.unauthorized();
        return true;
    }

    @RestControllerAdvice(basePackages = {"lab.ecommerce.catalog.shop", "lab.ecommerce.inventory.shop",
            "lab.ecommerce.order.shop", "lab.ecommerce.customer", "lab.ecommerce.payment", "lab.ecommerce.fulfillment"})
    public static class Errors {
        @ExceptionHandler(DuplicateKeyException.class)
        ProblemDetail duplicate() {
            return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "记录已存在或请求重复");
        }

        @ExceptionHandler(ResponseStatusException.class)
        ProblemDetail domain(ResponseStatusException error) {
            return ProblemDetail.forStatusAndDetail(error.getStatusCode(), error.getReason());
        }
    }
}
