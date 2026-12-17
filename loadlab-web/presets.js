const services = [
  [
    "商品",
    "8081/products",
    '{"name":"{{product}}-{{index}}","priceCents":{{rand:990:99900}}}',
  ],
  [
    "订单",
    "8082/orders",
    '{"userId":{{rand:1:10000}},"productId":{{id}},"quantity":{{rand:1:5}}}',
  ],
  [
    "库存",
    "8083/inventory",
    '{"productId":{{index}},"quantity":{{rand:100:5000}}}',
    '{"quantity":20,"expectedQuantity":12}',
  ],
];
const groups = {
  模拟服务: [
    ["稳定响应", "GET", "8791/ok"],
    ["故障恢复", "GET", "8791/recovery"],
  ],
};
for (const [name, path, create, update = create] of services) {
  groups[name] = [
    [name + "详情", "GET", path + "/{{id}}"],
    [name + "列表", "GET", path + "?limit=20"],
    [name + "分页", "GET", path + "/page?page={{id}}&size=20"],
    [
      name === "库存" ? "批量初始化库存" : "批量创建" + name,
      "POST",
      path,
      create,
    ],
    ["修改" + name, "PUT", path + "/{{index}}", update],
    ["删除" + name, "DELETE", path + "/{{index}}"],
  ];
}
groups.订单.push(["按用户查询订单", "GET", "8082/orders?userId={{id}}"]);
groups.库存.push(["库存就绪", "GET", "8083/health/ready"]);
export const presets = Object.entries(groups).flatMap(([group, rows]) =>
  rows.map(([label, Method, path, Body = ""]) => ({
    group,
    label,
    Method,
    Target: "http://127.0.0.1:" + path,
    Body,
  })),
);
export const groupNames = Object.keys(groups);
export function defaultsFor(p) {
  const { Method, Target, Body } = p;
  const limits =
    Method === "GET"
      ? {}
      : Method === "POST"
        ? { Workers: 5, Rate: 20, Seconds: 60, Limit: 100 }
        : { Workers: 1, Rate: 1, Limit: 1 };
  return { Method, Target, Body, ...limits };
}
