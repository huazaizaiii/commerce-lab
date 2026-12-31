package lab.ecommerce.catalog.shop;

import java.util.List;
import lab.ecommerce.catalog.domain.store.Product;
import lab.ecommerce.catalog.domain.store.Product.*;
import lab.ecommerce.platform.Contracts.Offer;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import static lab.ecommerce.platform.Checks.*;

@RestController
@RequestMapping("/v2")
public class StoreCatalog {
    private final JdbcClient db;
    private final Campaigns campaigns;
    private static final String VARIANTS = "SELECT s.*,NULL AS campaign_id FROM shop_sku s ";
    public StoreCatalog(JdbcClient db, Campaigns campaigns) { this.db = db; this.campaigns = campaigns; }

    private List<Sku> price(List<Sku> skus, boolean shop) {
        if (!shop) return skus;
        long time = now();
        var active = campaigns.active(skus.stream().map(Sku::skuId).toList(),time);
        return skus.stream().map(s->s.priced(active.get(s.skuId()),time)).toList();
    }

    public record Variant(String skuCode, String variant, String barcode, int weightGrams, Price price) {}
    public record Create(String spuCode, String title, String description, String brand, String category,
                         String imageUrl, Status status, List<Variant> skus) {}
    public record Publication(Status status, long version) {}
    public record Reprice(Price price, boolean active, long version) {}

    @PostMapping("/admin/products")
    @Transactional
    public Listing create(@RequestBody Create input) {
        require(input.skus() != null && !input.skus().isEmpty() && input.skus().size() <= 100, "需要 1 到 100 个 SKU");
        String image = optional(input.imageUrl(), 500);
        require(image.isEmpty() || image.startsWith("https://"), "图片须为 HTTPS 地址");
        String product = id();
        long time = now();
        db.sql("""
                INSERT INTO shop_product(product_id,spu_code,title,description,brand,category,image_url,status,version,created_at,updated_at)
                VALUES(?,?,?,?,?,?,?,?,0,?,?)
                """).params(product, code(input.spuCode()), text(input.title(),160), optional(input.description(),2000),
                optional(input.brand(),80), text(input.category(),120), image,
                input.status() == null ? "DRAFT" : input.status().name(), time, time).update();
        for (Variant sku : input.skus()) {
            require(sku != null && sku.price() != null && sku.weightGrams() >= 0, "规格、价格或重量无效");
            db.sql("""
                    INSERT INTO shop_sku(sku_id,product_id,sku_code,variant,barcode,weight_grams,currency,
                        list_price_cents,unit_price_cents,active,version,created_at,updated_at)
                    VALUES (?,?,?,?,?,?,'CNY',?,?,TRUE,0,?,?)
                    """).params(id(), product, code(sku.skuCode()), text(sku.variant(),160), optional(sku.barcode(),48),
                    sku.weightGrams(), sku.price().listPriceCents(), sku.price().unitPriceCents(), time, time).update();
        }
        return listing(product, false);
    }

    @PutMapping("/admin/products/{product}/status")
    public Listing publish(@PathVariable String product, @RequestBody Publication body) {
        require(body.status() != null, "缺少商品状态");
        if (db.sql("UPDATE shop_product SET status=?,version=version+1,updated_at=? WHERE product_id=? AND version=?")
                .params(body.status().name(),now(),uuid(product),body.version()).update()!=1)
            throw conflict("商品版本冲突");
        return listing(product,false);
    }

    @PutMapping("/admin/skus/{sku}")
    public Sku reprice(@PathVariable String sku, @RequestBody Reprice body) {
        require(body.price()!=null, "缺少价格");
        if (db.sql("""
                UPDATE shop_sku SET list_price_cents=?,unit_price_cents=?,active=?,version=version+1,updated_at=?
                WHERE sku_id=? AND version=?
                """).params(body.price().listPriceCents(),body.price().unitPriceCents(),body.active(),now(),
                uuid(sku),body.version()).update()!=1) throw conflict("SKU 版本冲突");
        return db.sql(VARIANTS+"WHERE sku_id=?").param(sku).query(Sku.class).single();
    }

    @GetMapping("/shop/products")
    public List<Listing> browse(@RequestParam(defaultValue="") String q, @RequestParam(defaultValue="0") int page) {
        return list(q,page,true);
    }

    @GetMapping("/admin/products")
    public List<Listing> manage(@RequestParam(defaultValue="") String q, @RequestParam(defaultValue="0") int page) {
        return list(q,page,false);
    }

    private List<Listing> list(String q, int page, boolean shop) {
        require(page >= 0 && page <= 10000 && q.length() <= 100, "分页或关键词无效");
        var products = db.sql("SELECT * FROM shop_product WHERE " + (shop ? "status='ACTIVE' AND " : "") +
                "LOCATE(LOWER(?),LOWER(CONCAT(title,' ',brand,' ',category,' ',spu_code)))>0 ORDER BY created_at DESC,product_id LIMIT 24 OFFSET ?")
                .params(q.strip(),page*24).query(Product.class).list();
        if (products.isEmpty()) return List.of();
        var skus = price(db.sql(VARIANTS+"WHERE product_id IN (:ids)" +
                        (shop ? " AND active=TRUE" : "") + " ORDER BY sku_code")
                .param("ids",products.stream().map(Product::productId).toList()).query(Sku.class).list(),shop)
                .stream().collect(java.util.stream.Collectors.groupingBy(Sku::productId));
        return products.stream().map(p->new Listing(p,skus.getOrDefault(p.productId(),List.of()))).toList();
    }

    @GetMapping("/shop/products/{product}")
    public Listing get(@PathVariable String product) { return listing(product,true); }

    @PostMapping("/internal/skus/{sku}/verify")
    public void verify(@PathVariable String sku) {
        if (db.sql("SELECT sku_id FROM shop_sku WHERE sku_id=?").param(uuid(sku))
                .query(String.class).optional().isEmpty()) throw missing();
    }

    private Listing listing(String id, boolean shop) {
        Product product = db.sql("SELECT * FROM shop_product WHERE product_id=?" + (shop ? " AND status='ACTIVE'" : ""))
                .param(uuid(id)).query(Product.class).optional().orElseThrow(lab.ecommerce.platform.Checks::missing);
        return new Listing(product,price(db.sql(VARIANTS+"WHERE product_id=?" +
                (shop ? " AND active=TRUE" : "") + " ORDER BY sku_code").param(id).query(Sku.class).list(),shop));
    }

    @PostMapping({"/internal/offers","/shop/skus"})
    public List<Offer> offers(@RequestBody List<String> ids) {
        require(!ids.isEmpty() && ids.size() <= 50,"SKU 数量无效");
        ids.forEach(lab.ecommerce.platform.Checks::uuid);
        long time = now();
        var live = campaigns.active(ids,time);
        return db.sql("""
                SELECT s.sku_id,s.product_id,p.title,s.sku_code,s.variant,p.image_url,s.weight_grams,
                       s.list_price_cents,s.unit_price_cents,s.currency,s.version,NULL AS campaign_id
                FROM shop_sku s JOIN shop_product p ON p.product_id=s.product_id
                WHERE p.status='ACTIVE' AND s.active=TRUE AND s.sku_id IN (:ids)
                ORDER BY s.sku_id
                """).param("ids",ids).query(Offer.class).list().stream().map(o->{
                    var campaign = live.get(o.skuId());
                    if (campaign==null || !campaign.applies(time,o.unitPriceCents())) return o;
                    return new Offer(o.skuId(),o.productId(),o.title(),o.skuCode(),o.variant(),o.imageUrl(),
                            o.weightGrams(),o.listPriceCents(),campaign.promoPriceCents(),o.currency(),o.version(),campaign.campaignId());
                }).toList();
    }
}
