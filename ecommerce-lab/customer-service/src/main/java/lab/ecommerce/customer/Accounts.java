package lab.ecommerce.customer;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Locale;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import lab.ecommerce.customer.domain.Customer;
import lab.ecommerce.platform.Platform;
import lab.ecommerce.platform.Contracts.Principal;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import static lab.ecommerce.platform.Checks.*;

@RestController
@RequestMapping("/v2")
public class Accounts implements Platform.Sessions {
    private final JdbcClient db;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final HexFormat HEX = HexFormat.of();

    public Accounts(JdbcClient db) { this.db = db; }

    public record Credentials(String email, String password, String displayName) {}
    public record Token(String token) {}
    private record Login(String customerId, String passwordHash, String salt) {}

    private static String random(int bytes) {
        byte[] data = new byte[bytes];
        RANDOM.nextBytes(data);
        return HEX.formatHex(data);
    }

    private static String digest(String token) {
        try {
            return HEX.formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    private static byte[] hash(String password, String salt) {
        var spec = new PBEKeySpec(password.toCharArray(),HEX.parseHex(salt),600_000,256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
        finally { spec.clearPassword(); }
    }

    private String email(Credentials body) {
        String email = text(body.email(),254).toLowerCase(Locale.ROOT);
        require(email.matches("[^ @]+@[^ @]+[.][^ @]+") && body.password()!=null &&
                body.password().length()>=12 && body.password().length()<=128, "请输入邮箱及 12 到 128 位密码");
        return email;
    }

    @PostMapping("/auth/register")
    @Transactional
    public Customer.Session register(@RequestBody Credentials body) {
        String email = email(body), customer = id(), salt = random(16);
        db.sql("""
                INSERT INTO customer(customer_id,email,display_name,member_level,status,locale,password_hash,salt,created_at,updated_at)
                VALUES(?,?,?,'STANDARD','ACTIVE','zh-CN',?,?,?,?)
                """).params(customer,email,text(body.displayName(),80),HEX.formatHex(hash(body.password(),salt)),salt,now(),now()).update();
        return issue(customer);
    }

    @PostMapping("/auth/login")
    public Customer.Session login(@RequestBody Credentials body) {
        var account = db.sql("SELECT customer_id,password_hash,salt FROM customer WHERE email=? AND status='ACTIVE'")
                .param(email(body)).query(Login.class).optional();
        byte[] candidate = hash(body.password(), account.map(Login::salt).orElseGet(()->random(16)));
        if (account.isEmpty() || !MessageDigest.isEqual(candidate, HEX.parseHex(account.get().passwordHash())))
            throw unauthorized();
        return issue(account.get().customerId());
    }

    private Customer.Session issue(String customer) {
        String token = random(32);
        long expires = now()+86400000;
        db.sql("INSERT INTO customer_session(token_hash,customer_id,created_at,expires_at) VALUES(?,?,?,?)")
                .params(digest(token),customer,now(),expires).update();
        return new Customer.Session(token,expires,profile(customer));
    }

    @GetMapping("/me/profile")
    public Customer profile(@RequestAttribute("buyer") String customer) {
        return db.sql("SELECT customer_id,email,display_name,member_level,status,locale,created_at,updated_at FROM customer WHERE customer_id=?")
                .param(customer).query(Customer.class).single();
    }

    @PostMapping("/me/logout")
    public void logout(@RequestHeader("Authorization") String auth) {
        db.sql("DELETE FROM customer_session WHERE token_hash=?").param(digest(auth.substring(7))).update();
    }

    @PostMapping("/internal/sessions/resolve")
    public Principal principal(@RequestBody Token input) { return new Principal(resolve(text(input.token(),64))); }

    @Override public String resolve(String token) {
        return db.sql("""
                SELECT s.customer_id FROM customer_session s JOIN customer c ON c.customer_id=s.customer_id
                WHERE s.token_hash=? AND s.expires_at>? AND c.status='ACTIVE'
                """).params(digest(token),now()).query(String.class).optional().orElse(null);
    }
}
