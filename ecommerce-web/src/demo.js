import { displayValue, tabs } from './resources'

const items = [
  ['无线降噪耳机', '声屿', 699],
  ['便携蓝牙音箱', '声屿', 329],
  ['机械键盘 K75', '极光', 459],
  ['双模无线鼠标', '极光', 189],
  ['磁吸充电宝', '闪电', 229],
  ['高清投影仪', '光年', 1899],
  ['原木阅读灯', '木舍', 299],
  ['陶瓷马克杯', '木舍', 79],
  ['香薰加湿器', '云间', 159],
  ['亚麻抱枕', '云间', 99],
  ['真空保温杯', '山野', 129],
  ['轻量徒步背包', '山野', 399],
  ['折叠露营椅', '山野', 269],
  ['瑜伽垫', '律动', 139],
  ['防晒外套', '风里', 359],
  ['纯棉短袖', '风里', 119],
  ['帆布托特包', '风里', 89],
  ['手冲咖啡壶', '一刻', 199],
  ['精品咖啡豆', '一刻', 128],
  ['冷萃咖啡液', '一刻', 59],
]
const now = Date.now()
const catalog = items.map(([name, brand, price], i) => ({
  id: 1001 + i,
  name,
  brand,
  priceCents: price * 100,
  sku: 'CL-' + (1001 + i),
  category: i < 6 ? '数码电子' : i < 11 ? '家居生活' : i < 15 ? '运动户外' : i < 18 ? '服饰配件' : '食品饮料',
  status: i === 19 ? 'ARCHIVED' : i === 16 ? 'DRAFT' : 'ACTIVE',
  createdAt: now - 60 * 86400000,
  updatedAt: now,
}))
function stock(row) {
  return { ...row, onHand: row.quantity + row.reservedQuantity, lowStock: row.quantity <= row.reorderPoint }
}
const inventory = catalog.map(({ id }, i) =>
  stock({
    productId: id,
    quantity: [3, 46, 8, 52, 0, 33, 6, 85, 18, 44, 39, 9][i] ?? 30,
    warehouseCode: 'MAIN',
    reorderPoint: 10,
    reservedQuantity: i % 5,
    version: 0,
    updatedAt: now,
  }),
)
function order(row) {
  return {
    ...row,
    status: 'PENDING',
    totalCents: row.unitPriceCents == null ? null : row.unitPriceCents * row.quantity,
  }
}
const orders = []
for (let day = 0; day < 30; day++) {
  const count = [4, 5, 2, 3, 4, 2, 3, 5, 3, 2, 4, 3, 2, 3][day % 14] - (day >= 14 ? 1 : 0)
  for (let j = 0; j < count; j++) {
    const p = catalog[(day * 7 + j * 3 + 1) % 16]
    const date = new Date(now)
    date.setDate(date.getDate() - day)
    if (day) date.setHours(18 - j * 2, 26, 0)
    else date.setTime(now - (j * (now - new Date(now).setHours(0, 0, 0, 0))) / 5)
    orders.push(
      order({
        id: 20261086 - orders.length,
        userId: 8100 + orders.length,
        productId: p.id,
        productName: p.name,
        quantity: 1 + ((day + j) % 3),
        unitPriceCents: p.priceCents,
        createdAt: +date,
        updatedAt: +date,
      }),
    )
  }
}
const data = { catalog, inventory, orders }
export async function demoRequest(path, { method = 'GET', body } = {}) {
  const url = path.split('?')[0]
  const tab = tabs.find((t) => url === t.path || url.startsWith(t.path + '/'))
  const list = data[tab.key]
  if (method === 'GET' && url === tab.path) return list.slice(0, 100)
  if (url === tab.path + '/page' || url === tab.path + '/count') {
    const { keyword, state, sort, ascending, page, size } = Object.fromEntries(
      new URLSearchParams(path.split('?')[1]),
    )
    const status = tab.columns.find((c) => c.kind === 'status')
    const result = list.filter(
      (row) =>
        (!state || displayValue(status, row[status.key]) === state) &&
        (!keyword ||
          tab.columns.some((c) => String(displayValue(c, row[c.key])).toLowerCase().includes(keyword))),
    )
    if (url === tab.path + '/count') return { total: result.length }
    if (sort)
      result.sort(
        (a, b) =>
          String(a[sort] ?? '').localeCompare(String(b[sort] ?? ''), 'zh-CN', { numeric: true }) *
          (ascending === 'true' ? 1 : -1),
      )
    return { hasNext: result.length > page * size, items: result.slice((page - 1) * size, page * size) }
  }
  const create = method === 'POST'
  const id = create
    ? body.productId && tab.key === 'inventory'
      ? body.productId
      : Math.max(0, ...list.map((r) => r[tab.id])) + 1
    : Number(url.split('/').pop())
  const i = list.findIndex((r) => r[tab.id] === id)
  if (create && i >= 0) throw new Error('该记录已存在')
  if (!create && i < 0) throw Object.assign(new Error('记录不存在'), { status: 404 })
  if (method === 'GET') return list[i]
  if (method === 'DELETE') {
    list.splice(i, 1)
    return
  }
  const row = { createdAt: Date.now(), ...list[i], ...body, [tab.id]: id, updatedAt: Date.now() }
  if (tab.key === 'catalog') {
    row.sku = (row.sku || 'CL-' + id).toUpperCase()
    if (list.some((p) => p.id !== id && p.sku === row.sku)) throw new Error('SKU 已存在')
  }
  const result =
    tab.key === 'orders'
      ? order(row)
      : tab.key === 'inventory'
        ? stock({ ...row, version: (row.version ?? -1) + 1 })
        : row
  if (create) list.unshift(result)
  else list[i] = result
  return result
}
