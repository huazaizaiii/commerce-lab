package lab.ecommerce.detail;

import io.micrometer.core.instrument.MeterRegistry;

record DetailMetrics(MeterRegistry registry) {
    void count(String event) {
        registry.counter("lab.detail.events", "event", event).increment();
    }
}
