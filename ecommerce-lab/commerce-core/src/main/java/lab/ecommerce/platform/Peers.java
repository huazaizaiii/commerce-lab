package lab.ecommerce.platform;

import java.time.Duration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/** Bounded network calls. No implicit retries of writes. */
public final class Peers {
    public enum Service {
        CATALOG(8081), INVENTORY(8083), CUSTOMER(8084), PAYMENT(8085), FULFILLMENT(8086);
        final int port;
        Service(int port) { this.port = port; }
    }

    private final RestClient client;
    private final Environment env;

    public Peers(Environment env) {
        this.env = env;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(5));
        String secret = env.getProperty("commerce.service.key", "");
        client = RestClient.builder().requestFactory(factory).defaultHeader("X-Service-Key", secret)
                .defaultStatusHandler(status -> status.isError(), (req, res) -> {
                    int status = res.getStatusCode().value();
                    if (status == 404) throw Checks.missing();
                    if (status == 409) throw Checks.conflict("业务条件不满足，请检查商品、库存或交易状态");
                    throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "下游服务暂不可用");
                }).build();
    }

    public <T> T post(Service service, String path, Object data, Class<T> type) {
        String url = env.getProperty("commerce." + service.name().toLowerCase(java.util.Locale.ROOT) + ".url",
                "http://127.0.0.1:" + service.port);
        try {
            T response = client.post().uri(url + "/v2/internal/" + path).body(data).retrieve().body(type);
            if (response == null && type != Void.class) throw new RestClientException("Missing response");
            return response;
        } catch (RestClientException failure) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, service + " 暂不可用", failure);
        }
    }

    public void send(Service service, String path, Object data) {
        post(service, path, data, Void.class);
    }
}
