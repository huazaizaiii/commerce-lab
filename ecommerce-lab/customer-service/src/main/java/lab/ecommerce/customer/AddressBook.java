package lab.ecommerce.customer;

import java.util.List;
import lab.ecommerce.platform.Checks;
import lab.ecommerce.platform.Contracts.Address;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import static lab.ecommerce.platform.Checks.*;

@RestController
@RequestMapping("/v2")
public class AddressBook {
    private final JdbcClient db;
    public AddressBook(JdbcClient db) { this.db = db; }

    public record NewAddress(String recipient, String phone, String countryCode, String province, String city,
                             String district, String street, String postalCode, boolean isDefault) {}
    public record Lookup(String customerId, String addressId) {}

    @GetMapping("/me/addresses")
    public List<Address> list(@RequestAttribute String buyer) {
        return db.sql("SELECT * FROM delivery_address WHERE customer_id=? ORDER BY is_default DESC,created_at DESC")
                .param(buyer).query(Address.class).list();
    }

    @PostMapping("/me/addresses")
    @Transactional
    public Address add(@RequestAttribute String buyer, @RequestBody NewAddress a) {
        String phone = text(a.phone(),20), country = code(a.countryCode());
        require(phone.matches("[+]?[0-9]{7,15}") && country.equals("CN"), "仅支持中国境内配送，请检查电话");
        db.sql("SELECT customer_id FROM customer WHERE customer_id=? FOR UPDATE").param(buyer).query(String.class).single();
        int count = db.sql("SELECT COUNT(*) FROM delivery_address WHERE customer_id=?").param(buyer).query(Integer.class).single();
        require(count<30,"最多保存 30 个地址");
        if (a.isDefault()) db.sql("UPDATE delivery_address SET is_default=FALSE WHERE customer_id=?").param(buyer).update();
        String address = id();
        db.sql("""
                INSERT INTO delivery_address(address_id,customer_id,recipient,phone,country_code,province,city,district,
                    street,postal_code,is_default,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)
                """).params(address,buyer,text(a.recipient(),80),phone,country,text(a.province(),80),text(a.city(),80),
                text(a.district(),80),text(a.street(),240),optional(a.postalCode(),16),a.isDefault() || count==0,now()).update();
        return lookup(new Lookup(buyer,address));
    }

    @PostMapping("/internal/address")
    public Address lookup(@RequestBody Lookup input) {
        return db.sql("SELECT * FROM delivery_address WHERE customer_id=? AND address_id=?")
                .params(uuid(input.customerId()),uuid(input.addressId())).query(Address.class).optional().orElseThrow(Checks::missing);
    }

    @DeleteMapping("/me/addresses/{address}")
    @Transactional
    public void remove(@RequestAttribute String buyer, @PathVariable String address) {
        db.sql("SELECT customer_id FROM customer WHERE customer_id=? FOR UPDATE").param(buyer).query(String.class).single();
        var previous = lookup(new Lookup(buyer,address));
        db.sql("DELETE FROM delivery_address WHERE customer_id=? AND address_id=?").params(buyer,address).update();
        if (previous.isDefault()) list(buyer).stream().findFirst().ifPresent(next->
                db.sql("UPDATE delivery_address SET is_default=TRUE WHERE address_id=?").param(next.addressId()).update());
    }
}
