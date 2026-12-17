package lab.ecommerce.baseline;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Import({JdbcMetrics.class, ResponseMetrics.class})
public class ApiDelay implements WebMvcConfigurer, HandlerInterceptor {
    private final ConcurrentHashMap<Tags, AtomicInteger> gauges = new ConcurrentHashMap<>();
    private final long millis;
    private final MeterRegistry registry;

    public ApiDelay(@Value("${lab.api.delay-ms:20}") long millis, MeterRegistry registry) {
        if (millis < 0) throw new IllegalArgumentException("lab.api.delay-ms must be non-negative");
        this.millis = millis;
        this.registry = registry;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/products/**", "/orders/**", "/inventory/**", "/lab/**");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod)) return true;
        String uri = (String) request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        var stages = new RequestStages(registry, gauges, request.getMethod(), uri);
        request.setAttribute(RequestStages.KEY, stages);
        if (millis > 0) {
            stages.start("delay");
            try {
                Thread.sleep(millis);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                stages.finish("error");
                response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
                return false;
            }
            stages.finish("ok");
        }
        stages.start("app");
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        if (request.getAttribute(RequestStages.KEY) instanceof RequestStages stages) {
            stages.finish(ex == null ? "ok" : "error");
        }
    }
}
