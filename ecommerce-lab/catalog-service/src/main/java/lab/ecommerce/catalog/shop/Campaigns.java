package lab.ecommerce.catalog.shop;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lab.ecommerce.catalog.domain.store.Campaign;
import lab.ecommerce.platform.Checks;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import static lab.ecommerce.platform.Checks.*;

@RestController
@RequestMapping("/v2/admin/campaigns")
public class Campaigns {
    private final JdbcClient db;
    public Campaigns(JdbcClient db) { this.db=db; }

    public record Plan(String skuId,String campaignCode,String title,long promoPriceCents,long startsAt,long endsAt) {}

    @PostMapping
    @Transactional
    public Campaign schedule(@RequestBody Plan plan) {
        String sku=uuid(plan.skuId());
        long base = db.sql("SELECT unit_price_cents FROM shop_sku WHERE sku_id=? FOR UPDATE")
                .param(sku).query(Long.class).optional().orElseThrow(Checks::missing);
        require(plan.startsAt()>0 && plan.startsAt()<plan.endsAt() && plan.endsAt()>now(),"活动时间无效");
        require(plan.promoPriceCents()>0 && plan.promoPriceCents()<base,"促销价须低于当前售价");
        if (!db.sql("""
                SELECT campaign_id FROM sku_campaign WHERE sku_id=? AND cancelled_at IS NULL
                    AND starts_at<? AND ends_at>? FOR UPDATE
                """).params(sku,plan.endsAt(),plan.startsAt()).query(String.class).list().isEmpty())
            throw conflict("同一规格的促销时段不能重叠");
        Campaign c = new Campaign(id(),sku,code(plan.campaignCode()),text(plan.title(),100),
                plan.promoPriceCents(),plan.startsAt(),plan.endsAt(),now(),null);
        db.sql("""
                INSERT INTO sku_campaign(campaign_id,sku_id,campaign_code,title,promo_price_cents,starts_at,ends_at,created_at)
                VALUES(?,?,?,?,?,?,?,?)
                """).params(c.campaignId(),sku,c.campaignCode(),c.title(),c.promoPriceCents(),c.startsAt(),c.endsAt(),c.createdAt()).update();
        return c;
    }

    @GetMapping
    public List<Campaign> list(@RequestParam String skuId) {
        return db.sql("SELECT * FROM sku_campaign WHERE sku_id=? ORDER BY starts_at DESC LIMIT 100")
                .param(uuid(skuId)).query(Campaign.class).list();
    }

    @DeleteMapping("/{campaign}")
    public void cancel(@PathVariable String campaign) {
        db.sql("UPDATE sku_campaign SET cancelled_at=? WHERE campaign_id=? AND cancelled_at IS NULL")
                .params(now(),uuid(campaign)).update();
    }

    public Map<String,Campaign> active(Collection<String> skus, long time) {
        if (skus.isEmpty()) return Map.of();
        return db.sql("""
                SELECT * FROM sku_campaign WHERE sku_id IN (:skus) AND cancelled_at IS NULL
                    AND starts_at<=:time AND ends_at>:time
                """).param("skus",skus).param("time",time).query(Campaign.class).list().stream()
                .collect(Collectors.toMap(Campaign::skuId,Function.identity()));
    }
}
