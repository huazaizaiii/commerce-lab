package lab.ecommerce.detail;

/** Trusted schema metadata provided by the service, never derived from an HTTP request. */
public record DetailTable<T>(Class<T> type, String table, String idColumn) {}
