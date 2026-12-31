"""Local-only storefront with disposable catalog, inventory and account data."""
import os
import secrets
import signal
import socket
import subprocess
import sys
from tempfile import NamedTemporaryFile
from shop_runtime import run, ROOT


def seed(shop):
    for i,(title,category,variants) in enumerate([
            ("白瓷手冲滤杯","手冲器具",[("雾白 · 1–2 杯",8900),("雾白 · 2–4 杯",11900)]),
            ("云南小粒咖啡豆","精品咖啡",[("中浅烘焙 · 200g",6800),("深烘焙 · 200g",7200)]),
            ("玻璃分享壶","手冲器具",[("透明 · 360ml",7500),("琥珀 · 600ml",9900)]),
            ("不锈钢手冲壶","手冲器具",[("哑黑 · 600ml",16800),("银色 · 600ml",15800)]),
            ("锥形滤纸","耗材",[("原色 · 100 张",2900)]),
            ("陶瓷拿铁杯","咖啡杯",[("海盐蓝 · 240ml",6500),("燕麦色 · 240ml",6500)])]):
        sku=[dict(skuCode=f"CL-{i}-{n}",variant=label,weightGrams=250,
                  price=dict(listPriceCents=price+1000,unitPriceCents=price)) for n,(label,price) in enumerate(variants)]
        product=shop.call("catalog","admin/products",dict(spuCode=f"CL-{i}",title=title,brand="日常器物",
                          category=category,status="ACTIVE",skus=sku),admin=True)
        for variant in product["skus"]:
            shop.call("inventory","admin/stock",dict(skuId=variant["skuId"],warehouseCode="MAIN",
                      delta=20,reorderPoint=3,reason="演示初始库存"),admin=True,key=secrets.token_hex(12))


if __name__=="__main__":
    signal.signal(signal.SIGTERM,lambda *args: sys.exit(0))
    try:
        with run(demo=True) as shop:
            seed(shop)
            with socket.socket() as probe:
                try:
                    probe.bind(("127.0.0.1", int(os.getenv("SHOP_PORT", "25173"))))
                except OSError:
                    if "SHOP_PORT" in os.environ:
                        raise
                    probe.bind(("127.0.0.1", 0))
                port = probe.getsockname()[1]
            print(f"临时演示环境，关闭后清空。商城 http://127.0.0.1:{port}/shop",flush=True)
            # Keep the disposable operator credential out of console/CI logs.
            with NamedTemporaryFile(mode="w",suffix=".txt",prefix="operator-",dir=shop.directory,delete=False) as secret:
                secret.write(shop.admin + chr(10))
                print("临时运营密钥文件",secret.name,flush=True)
            print("停止本次演示可按 Ctrl+C，或执行 kill -TERM",os.getpid(),flush=True)
            web=subprocess.Popen(["node","node_modules/vite/bin/vite.js","--host","127.0.0.1",
                                  "--port",str(port),"--strictPort"],cwd=ROOT.parent/"ecommerce-web",
                    env={**os.environ,"ORDERS_API_URL":shop.urls["order"],
                         "INVENTORY_API_URL":shop.urls["inventory"],"CATALOG_API_URL":shop.urls["catalog"],
                         "CUSTOMERS_API_URL":shop.urls["customer"]})
            try:
                if web.wait():
                    raise RuntimeError("商城前端启动失败")
            finally:
                web.terminate()
                web.wait()
    except KeyboardInterrupt:
        pass
