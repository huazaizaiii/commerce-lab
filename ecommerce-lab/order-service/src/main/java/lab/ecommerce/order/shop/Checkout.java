package lab.ecommerce.order.shop;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import lab.ecommerce.order.domain.sales.Sale.*;
import lab.ecommerce.platform.Checks;
import lab.ecommerce.platform.Contracts.*;
import lab.ecommerce.platform.Peers;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import static lab.ecommerce.platform.Checks.*;
import static lab.ecommerce.platform.Peers.Service.*;

@RestController
@RequestMapping("/v2/me")
public class Checkout {
    private final JdbcClient db;
    private final Peers peers;
    private final ObjectMapper json;
    private final TransactionTemplate transactions;
    private final long freight, freeAbove;
    private final String warehouse;

    public Checkout(JdbcClient db, Peers peers, ObjectMapper json, TransactionTemplate transactions,
                    @Value("${commerce.freight.cents:0}") long freight,
                    @Value("${commerce.freight.free-above:99999999999999}") long freeAbove,
                    @Value("${commerce.warehouse:MAIN}") String warehouse) {
        this.db=db; this.peers=peers; this.json=json;
        this.transactions=transactions;
        require(freight>=0 && freight<=10000000 && freeAbove>=0,"运费配置无效");
        this.freight=freight; this.freeAbove=freeAbove; this.warehouse=code(warehouse);
    }

    public record Change(int quantity, boolean selected) {}
    public record Preview(String addressId, List<Item> items) {}

    @GetMapping("/cart")
    public List<CartItem> cart(@RequestAttribute String buyer) {
        return db.sql("SELECT sku_id,quantity,selected,revision,updated_at FROM cart_item WHERE customer_id=? ORDER BY sku_id")
                .param(buyer).query(CartItem.class).list();
    }

    @PutMapping("/cart/{sku}")
    public void put(@RequestAttribute String buyer, @PathVariable String sku, @RequestBody Change input) {
        uuid(sku);
        require(input.quantity()>0 && input.quantity()<=99,"购买数量须在 1 到 99 之间");
        if (input.selected() && peers.post(CATALOG,"offers",List.of(sku),Offer[].class).length!=1)
            throw conflict("该规格已不可售");
        transactions.executeWithoutResult(tx -> changeCart(buyer,sku,input));
    }

    private void changeCart(String buyer,String sku,Change input) {
        if (db.sql("UPDATE cart_item SET quantity=?, selected=?, revision=?, updated_at=? WHERE customer_id=? AND sku_id=?")
                .params(input.quantity(),input.selected(),id(),now(),buyer,sku).update()==0) {
            require(input.selected(), "新增加的商品须可售");
            require(cart(buyer).size()<50,"购物车最多支持 50 个规格");
            db.sql("INSERT INTO cart_item(customer_id,sku_id,quantity,selected,revision,updated_at) VALUES(?,?,?,?,?,?)")
                    .params(buyer,sku,input.quantity(),input.selected(),id(),now()).update();
        }
    }

    @DeleteMapping("/cart/{sku}")
    public void remove(@RequestAttribute String buyer, @PathVariable String sku) {
        db.sql("DELETE FROM cart_item WHERE customer_id=? AND sku_id=?").params(buyer,uuid(sku)).update();
    }

    @PostMapping("/quotes")
    public Quote preview(@RequestAttribute String buyer, @RequestBody Preview request) {
        var quote = price(buyer,request);
        db.sql("INSERT INTO checkout_quote(quote_id,customer_id,snapshot,created_at,expires_at) VALUES(?,?,?,?,?)")
                .params(quote.quoteId(),buyer,encode(quote),quote.createdAt(),quote.expiresAt()).update();
        return quote;
    }

    private Quote price(String buyer, Preview request) {
        boolean fromCart = request.items()==null;
        Map<String,Integer> quantities = new TreeMap<>();
        Map<String,String> revisions = new HashMap<>();
        if (fromCart) {
            for (CartItem item : cart(buyer)) if (item.selected()) {
                quantities.put(item.skuId(),item.quantity());
                revisions.put(item.skuId(),item.revision());
            }
        } else {
            for (Item item : request.items())
                require(item!=null && quantities.put(item.skuId(),item.quantity())==null,"SKU 为空或重复");
        }
        require(!quantities.isEmpty() && quantities.size()<=50,"每单需要 1 到 50 个 SKU");
        Address address = peers.post(CUSTOMER,"address",Map.of("customerId",buyer,"addressId",uuid(request.addressId())),Address.class);
        Offer[] offers = peers.post(CATALOG,"offers",quantities.keySet(),Offer[].class);
        if (offers.length!=quantities.size()) throw conflict("部分商品已下架或规格不存在");
        var lines = Arrays.stream(offers).map(o->Line.priced(o,quantities.get(o.skuId()),revisions.get(o.skuId()))).toList();
        long created = now();
        return new Quote(id(),buyer,address,lines,Amount.calculate(lines,freight,freeAbove),warehouse,fromCart,created,created+300000);
    }

    public Quote verify(String buyer, String quoteId) {
        var quote = decode(db.sql("SELECT snapshot FROM checkout_quote WHERE quote_id=? AND customer_id=?")
                .params(uuid(quoteId),buyer).query(String.class).optional().orElseThrow(Checks::missing),Quote.class);
        if (quote.expiresAt()<=now()) throw conflict("报价已过期");
        var live = price(buyer,new Preview(quote.address().addressId(),
                quote.fromCart() ? null : quote.lines().stream().map(Line::item).toList()));
        if (!live.lines().equals(quote.lines()) || !live.amount().equals(quote.amount()) ||
                !live.address().equals(quote.address()) || !live.warehouseCode().equals(quote.warehouseCode()) || quote.expiresAt()<=now())
            throw conflict("报价、地址或购物车发生变化，请重新确认");
        return quote;
    }

    String encode(Object record) {
        try { return json.writeValueAsString(record); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    <T> T decode(String data, Class<T> type) {
        try { return json.readValue(data,type); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }
}
