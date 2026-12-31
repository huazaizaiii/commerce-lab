"""End-to-end regression, including concurrency, isolation, crash recovery and compensation."""
from concurrent.futures import ThreadPoolExecutor
import time
from shop_runtime import run


def verify(shop):
    call = shop.call
    def admin(service, path, data=None, **kwargs):
        return call(service, "admin/"+path, data, admin=True, **kwargs)

    credentials = dict(displayName="张三", email="buyer@example.test", password="test-password-only")
    token = call("customer","auth/register",credentials)["token"]
    other = call("customer","auth/register",dict(credentials,email="other@example.test"))["token"]
    call("customer","auth/login",dict(credentials,password="wrong-password"),expected=(401,))
    session = call("customer","auth/login",credentials)["token"]
    call("customer","me/logout",{},token=session)
    call("order","me/cart",token=session,expected=(401,))
    call("order","admin/orders",token=token,expected=(401,))
    call("catalog","internal/offers",[],expected=(401,))
    address = call("customer","me/addresses",dict(recipient="张三",phone="13800000000",countryCode="CN",
        province="上海市",city="上海市",district="浦东新区",street="测试路 1 号"),token=token)["addressId"]
    call("customer","me/addresses/"+address,method="DELETE",token=other,expected=(404,))
    print("PASS identity, session revocation, admin/internal isolation, address ownership", flush=True)

    def variant(code, price):
        return dict(skuCode=code,variant=code,weightGrams=250,price=dict(listPriceCents=5000,unitPriceCents=price))
    listing=admin("catalog","products",dict(spuCode="TEA",title="茶",category="饮品",status="ACTIVE",
                                            skus=[variant("TEA-A",3800),variant("TEA-B",4200)]))
    a,b=[sku["skuId"] for sku in listing["skus"]]
    assert len(call("catalog","shop/products"))==1

    def adjust(sku, delta, key):
        return admin("inventory","stock",dict(skuId=sku,warehouseCode="MAIN",delta=delta,reason="盘点"),key=key)
    def stock(sku):
        s=admin("inventory","stock/"+sku)
        return s["available"],s["reserved"]
    adjust(a,10,"initial-a")
    adjust(a,10,"initial-a")
    admin("inventory","stock",dict(skuId=a,warehouseCode="MAIN",delta=10,reorderPoint=1,reason="盘点"),
          key="initial-a",expected=(409,))
    adjust(b,1,"initial-b")
    assert stock(a)==(10,0)

    def me(path, data=None, **kwargs):
        return call("order","me/"+path,data,token=token,**kwargs)
    def quote(qty=1):
        return me("quotes",dict(addressId=address,items=[dict(skuId=a,quantity=qty)]))["quoteId"]
    def submit(q, key, **kwargs):
        return me("orders",dict(quoteId=q,unitPriceCents=1),key=key,**kwargs)
    def wait(order, target, timeout=25):
        end=time.monotonic()+timeout
        while time.monotonic()<end:
            result=me("orders/"+order)
            if result["order"]["status"]==target:
                return result
            time.sleep(.2)
        raise AssertionError((target,result["order"]))
    old=quote()
    admin("catalog","skus/"+a,dict(version=0,active=True,price=dict(listPriceCents=5000,unitPriceCents=3900)),method="PUT")
    submit(old,"old-price",expected=(409,))
    now=int(time.time()*1000)
    plan=dict(skuId=a,campaignCode="NEW-PRICE",title="限时特价",promoPriceCents=3200,startsAt=now-1000,endsAt=now+3600000)
    campaign=admin("catalog","campaigns",plan)
    admin("catalog","campaigns",dict(plan,campaignCode="OVERLAP"),expected=(409,))
    assert call("catalog","shop/products")[0]["skus"][0]["unitPriceCents"]==3200
    discounted=me("quotes",dict(addressId=address,items=[dict(skuId=a,quantity=1)]))
    assert discounted["lines"][0]["campaignId"]==campaign["campaignId"] and discounted["amount"]["totalCents"]==3200
    admin("catalog","campaigns/"+campaign["campaignId"],method="DELETE")
    submit(discounted["quoteId"],"stale-campaign",expected=(409,))
    print("PASS promotional pricing, overlap and cancellation",flush=True)
    for sku in [a,b]:
        me("cart/"+sku,dict(quantity=2,selected=True),method="PUT")
    q=me("quotes",dict(addressId=address))
    assert q["amount"]["totalCents"]==16200
    rejected=submit(q["quoteId"],"no-stock")
    wait(rejected["order"]["orderId"],"REJECTED")
    assert stock(a)==(10,0) and stock(b)==(1,0) and len(me("cart"))==2
    print("PASS server pricing, stale quotes, multi-line rollback",flush=True)

    adjust(b,3,"replenish")
    q=me("quotes",dict(addressId=address))["quoteId"]
    order=submit(q,"first-order")["order"]["orderId"]
    wait(order,"PENDING_PAYMENT")
    assert me("cart")==[] and stock(a)==(8,2) and stock(b)==(2,2)
    assert submit(q,"first-order")["order"]["orderId"]==order
    submit(old,"first-order",expected=(409,))
    call("order","me/orders/"+order,token=other,expected=(404,))
    path="orders/"+order
    me(path+"/receive",{},expected=(409,))
    # Simulate a payment service outage. A committed charge command must recover automatically.
    shop.stop("payment")
    assert me(path+"/mock-pay",{})["order"]["status"]=="CHARGING"
    shop.start("payment")
    shop.ready("payment")
    wait(order,"PAID",45)
    me(path+"/mock-pay",{})
    me(path+"/cancel",{},expected=(409,))
    assert stock(a)==(8,2)
    payment=admin("payment","payments/"+order)
    assert payment["amountCents"]==16200
    check=admin("payment","reconciliations",dict(currency="CNY",transactionId=payment["transactionId"],amountCents=16200))
    assert check["outcome"]=="MATCHED"
    assert len(admin("fulfillment","fulfillments/"+order)["items"])==2
    tracking=dict(carrier="SF",trackingNumber="SF0001")
    admin("order",path+"/ship",tracking)
    wait(order,"SHIPPED")
    admin("order",path+"/ship",tracking)
    assert stock(a)==(8,0)
    me(path+"/receive",{})
    wait(order,"COMPLETED")
    product=listing["product"]["productId"]
    review_path=path+"/reviews/"+a
    rating=dict(rating=5,body="已购评价")
    call("order","me/"+review_path,rating,token=other,expected=(404,))
    review=me(review_path,rating)
    me(review_path,rating,expected=(409,))
    assert not call("order","shop/reviews/"+product)
    admin("order","reviews/"+review["reviewId"],dict(publish=True),method="PUT")
    public=call("order","shop/reviews/"+product)
    assert len(public)==1 and "orderId" not in public[0]
    print("PASS verified buyer reviews, moderation and public privacy",flush=True)
    me(path+"/returns",dict(reason="退货"))
    admin("order",path+"/inspection",dict(receivedAndResellable=True,decision="已验收"))
    detail=wait(order,"REFUNDED")
    assert detail["afterSale"]["status"]=="REFUNDED" and stock(a)==(10,0) and stock(b)==(4,0)
    assert len(admin("payment","payments/"+order+"/refunds"))==1
    for _ in range(60):
        inbox=call("customer","me/inbox",token=token)
        if any(msg["eventType"]=="REFUNDED" for msg in inbox):
            break
        time.sleep(.2)
    assert sum(msg["eventType"]=="REFUNDED" for msg in inbox)==1, inbox
    assert not call("customer","me/inbox",token=other)
    call("customer","me/inbox/"+inbox[0]["messageId"]+"/read",token=token,method="PUT")
    assert call("customer","me/inbox",token=token)[0]["readAt"] is not None
    print("PASS transactional outbox, inbox delivery, read status and buyer isolation",flush=True)
    print("PASS idempotency, outage recovery, payment, reconciliation, shipment, returns and refund",flush=True)

    quotes=[quote(7) for _ in range(4)]
    with ThreadPoolExecutor(4) as pool:
        ids=list(pool.map(lambda q:submit(q,q)["order"]["orderId"],quotes))
    time.sleep(1)
    statuses=[me("orders/"+i)["order"]["status"] for i in ids]
    assert statuses.count("PENDING_PAYMENT")==1 and statuses.count("REJECTED")==3, statuses
    assert stock(a)==(3,7)
    winner=ids[statuses.index("PENDING_PAYMENT")]
    me("orders/"+winner+"/cancel",{})
    wait(winner,"CANCELLED")
    assert stock(a)==(10,0)
    expiring=submit(quote(),"timeout-test")["order"]["orderId"]
    wait(expiring,"PENDING_PAYMENT")
    wait(expiring,"CANCELLED")
    assert stock(a)==(10,0)
    print("PASS concurrent checkout, cancellation and expiry release",flush=True)


if __name__=="__main__":
    with run() as runtime:
        verify(runtime)
