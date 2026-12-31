package lab.ecommerce.platform;

import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class Checks {
    private Checks() {}

    public static long now() { return System.currentTimeMillis(); }
    public static String id() { return UUID.randomUUID().toString(); }

    public static void require(boolean valid, String reason) {
        if (!valid) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }

    public static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "资源不存在");
    }

    public static ResponseStatusException unauthorized() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "身份无效或已过期");
    }

    public static ResponseStatusException conflict(String reason) {
        return new ResponseStatusException(HttpStatus.CONFLICT, reason);
    }

    public static String text(String value, int max) {
        require(value != null && !value.isBlank() && value.strip().length() <= max, "必填文本为空或过长");
        return value.strip();
    }

    public static String optional(String value, int max) {
        return value == null || value.isBlank() ? "" : text(value, max);
    }

    public static String code(String value) {
        String normalized = text(value, 48).toUpperCase(Locale.ROOT);
        require(normalized.matches("[A-Z0-9][A-Z0-9._-]{0,47}"), "编码格式错误");
        return normalized;
    }

    public static String key(String value) {
        require(value != null && value.matches("[a-z0-9-]{8,64}"), "请求标识须为 8 至 64 位小写字母、数字或短横线");
        return value;
    }

    public static String uuid(String value) {
        require(value != null && value.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"), "ID 格式错误");
        return value;
    }
}
