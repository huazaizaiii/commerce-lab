package lab.ecommerce.detail;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("lab.detail")
public record DetailSettings(
        boolean enabled,
        @DefaultValue("true") boolean bloomEnabled,
        @DefaultValue("8") int maxReads,
        @DefaultValue("50") int waitMs,
        @DefaultValue("4096") int localCapacity,
        @DefaultValue("2000") int localTtlMs,
        @DefaultValue("120") int ttlSeconds,
        @DefaultValue("30") int jitterSeconds,
        @DefaultValue("30") int negativeTtlSeconds,
        @DefaultValue("5000") int leaseMs,
        @DefaultValue("125") int lockWaitMs,
        @DefaultValue("24") int bloomBitsExponent,
        @DefaultValue("7") int bloomHashes) {
    public DetailSettings {
        if (maxReads < 1 || waitMs < 0 || localCapacity < 0 || localTtlMs < 0
                || jitterSeconds < 0 || ttlSeconds <= jitterSeconds || negativeTtlSeconds < 1
                || leaseMs < 1 || lockWaitMs < 0 || bloomBitsExponent < 10 || bloomBitsExponent > 28
                || bloomHashes < 1 || bloomHashes > 32)
            throw new IllegalArgumentException("Invalid lab.detail limits");
    }
}
