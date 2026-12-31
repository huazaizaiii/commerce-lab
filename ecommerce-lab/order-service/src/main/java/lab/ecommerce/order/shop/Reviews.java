package lab.ecommerce.order.shop;

import java.util.List;
import lab.ecommerce.platform.Checks;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import static lab.ecommerce.platform.Checks.*;

@RestController
@RequestMapping("/v2")
public class Reviews {
    private final JdbcClient db;
    public Reviews(JdbcClient db) { this.db=db; }

    public record Rating(int rating, String body) {}
    public record Review(String reviewId, String productId, String skuId, int rating, String body,
                         String status, long createdAt, Long moderatedAt) {}
    public record Moderation(boolean publish) {}

    @PostMapping("/me/orders/{order}/reviews/{sku}")
    @Transactional
    public Review create(@RequestAttribute String buyer, @PathVariable String order,
                         @PathVariable String sku, @RequestBody Rating input) {
        require(input.rating()>=1 && input.rating()<=5,"评分须为 1 至 5");
        String product=db.sql("""
                SELECT l.product_id FROM sales_line l JOIN sales_order o ON o.order_id=l.order_id
                WHERE l.order_id=? AND l.sku_id=? AND o.customer_id=? AND o.status='COMPLETED' FOR UPDATE
                """).params(uuid(order),uuid(sku),buyer).query(String.class).optional().orElseThrow(Checks::missing);
        String review=id();
        db.sql("""
                INSERT INTO product_review(review_id,order_id,sku_id,product_id,rating,body,status,created_at)
                VALUES(?,?,?,?,?,?,'PENDING',?)
                """).params(review,order,sku,product,input.rating(),text(input.body(),1000),now()).update();
        return get(review);
    }

    @GetMapping("/admin/reviews")
    public List<Review> pending() {
        return db.sql("SELECT * FROM product_review WHERE status='PENDING' ORDER BY created_at LIMIT 50")
                .query(Review.class).list();
    }

    @PutMapping("/admin/reviews/{review}")
    public Review moderate(@PathVariable String review,@RequestBody Moderation input) {
        if (db.sql("UPDATE product_review SET status=?,moderated_at=? WHERE review_id=? AND status='PENDING'")
                .params(input.publish()?"PUBLISHED":"REJECTED",now(),uuid(review)).update()!=1)
            throw conflict("无待审核评价");
        return get(review);
    }

    @GetMapping("/shop/reviews/{product}")
    public List<Review> published(@PathVariable String product) {
        return db.sql("SELECT * FROM product_review WHERE product_id=? AND status='PUBLISHED' ORDER BY created_at DESC LIMIT 50")
                .param(uuid(product)).query(Review.class).list();
    }

    private Review get(String review) {
        return db.sql("SELECT * FROM product_review WHERE review_id=?").param(review).query(Review.class).single();
    }
}
