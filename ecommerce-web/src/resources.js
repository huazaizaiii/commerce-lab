import { Boxes, Package, ReceiptText } from 'lucide-react'

const currency = new Intl.NumberFormat('zh-CN', { style: 'currency', currency: 'CNY' })
const integer = (key, label, options = {}) => ({
  key, label, type: 'number', min: 1, max: Number.MAX_SAFE_INTEGER, step: 1, ...options,
})

const states = { ACTIVE: '在售', DRAFT: '草稿', ARCHIVED: '已归档', PENDING: '待处理' }
const created = { key: 'createdAt', label: '创建时间', kind: 'time' }
const updated = { key: 'updatedAt', label: '更新时间', kind: 'time' }
const text = (key, label, maxLength, options = {}) => ({
  key, label, maxLength, type: 'text', optional: true, ...options,
})
const count = (key, label) => integer(key, label, { min: 0, max: 2147483647, initial: '0' })

export const tabs = [
  {
    key: 'catalog',
    label: '商品',
    description: '管理商品资料和销售价格。',
    path: '/api/catalog/products',
    id: 'id',
    idLabel: '商品 ID',
    icon: Package,
    fields: [
      { key: 'name', label: '商品名称', type: 'text', maxLength: 120, placeholder: '例如 精品咖啡豆' },
      { key: 'priceCents', label: '价格（元）', type: 'number', min: 0.01, step: 0.01, placeholder: '39.00' },
      text('sku', 'SKU', 48, { placeholder: '留空自动生成' }),
      { key: 'status', label: '销售状态', type: 'select', initial: 'ACTIVE',
        options: ['DRAFT', 'ACTIVE', 'ARCHIVED'].map(value => [value, states[value]]) },
      text('brand', '品牌', 80),
      text('category', '分类', 80),
      text('description', '商品描述', 1000, { type: 'textarea' }),
    ],
    details: [{ key: 'description', label: '商品描述' }, created, updated],
    columns: [
      { key: 'id', label: '商品 ID', kind: 'id' },
      { key: 'name', label: '商品名称', kind: 'name' },
      { key: 'sku', label: 'SKU', kind: 'code' },
      { key: 'brand', label: '品牌' },
      { key: 'category', label: '分类' },
      { key: 'status', label: '销售状态', kind: 'status' },
      { key: 'priceCents', label: '销售价格', kind: 'price' },
    ],
  },
  {
    key: 'orders',
    label: '订单',
    description: '创建和查询订单，管理用户、商品与购买数量。',
    path: '/api/orders/orders',
    id: 'id',
    idLabel: '订单 ID',
    icon: ReceiptText,
    fields: [
      integer('userId', '用户 ID', { placeholder: '例如 1' }),
      integer('productId', '商品 ID', { placeholder: '例如 1' }),
      integer('quantity', '购买数量', { max: 99, placeholder: '1–99' }),
      { key: 'unitPriceCents', label: '成交单价（元）', type: 'number', optional: true, min: 0.01, step: 0.01, placeholder: '留空表示未定价' },
      text('productName', '下单时商品名称', 120, { wide: true }),
      text('note', '订单备注', 500, { type: 'textarea' }),
    ],
    details: [{ key: 'note', label: '订单备注' }, created, updated],
    columns: [
      { key: 'id', label: '订单 ID', kind: 'id' },
      { key: 'userId', label: '用户 ID' },
      { key: 'productId', label: '商品 ID' },
      { key: 'productName', label: '商品名称', kind: 'name' },
      { key: 'quantity', label: '数量' },
      { key: 'unitPriceCents', label: '成交单价', kind: 'price' },
      { key: 'totalCents', label: '订单总额', kind: 'price' },
      { key: 'status', label: '状态', kind: 'status' },
    ],
  },
  {
    key: 'inventory',
    label: '库存',
    description: '按商品登记库存、查询可用量并调整数量。',
    path: '/api/inventory/inventory',
    id: 'productId',
    idLabel: '商品 ID',
    icon: Boxes,
    fields: [
      integer('productId', '商品 ID', { immutable: true, placeholder: '例如 1' }),
      integer('quantity', '可用库存', { min: 0, max: 2147483647, placeholder: '例如 50' }),
      text('warehouseCode', '仓库编码', 32, { optional: false, initial: 'MAIN' }),
      count('reservedQuantity', '已预留数量'),
      count('reorderPoint', '补货点'),
    ],
    details: [{ key: 'version', label: '版本号' }, updated],
    columns: [
      { key: 'productId', label: '商品 ID', kind: 'id' },
      { key: 'warehouseCode', label: '仓库编码' },
      { key: 'quantity', label: '可用库存', kind: 'stock' },
      { key: 'reservedQuantity', label: '已预留' },
      { key: 'onHand', label: '在库总量' },
      { key: 'reorderPoint', label: '补货点' },
      { key: 'lowStock', label: '库存状态', kind: 'status' },
    ],
  },
]

export function fieldValue(field, row) {
  const value = row?.[field.key]
  if (value == null) return field.initial ?? ''
  return field.key.endsWith('Cents') ? (value / 100).toFixed(2) : String(value)
}

export function formPayload(tab, values, original) {
  const payload = {}

  for (const field of tab.fields) {
    if (field.immutable && original) continue
    const value = values[field.key].trim()
    if (!value && field.optional) {
      if (field.key === 'sku' && original) throw new Error('已有 SKU 不能为空')
      if (field.key !== 'sku') payload[field.key] = field.type === 'number' ? null : ''
      continue
    }
    if (field.type !== 'number') {
      if (!value) throw new Error(`请填写${field.label}`)
      payload[field.key] = value
    } else {
      const number = Number(value)
      const normalized = field.key.endsWith('Cents') ? Math.round(number * 100) : number
      if (!value || !Number.isSafeInteger(normalized) || number < field.min || number > (field.max ?? Infinity)) {
        throw new Error(`请输入有效的${field.label}`)
      }
      payload[field.key] = normalized
    }
  }

  if (tab.key === 'inventory' && original) {
    payload.expectedQuantity = original.quantity
    payload.expectedVersion = original.version
  }
  return payload
}

export function displayValue(column, value) {
  if (value == null || value === '') return column.kind === 'price' ? '未定价' : '—'
  if (column.kind === 'time') return new Date(value).toLocaleString('zh-CN', { hour12: false })
  if (column.key === 'lowStock') return value ? '需补货' : '充足'
  if (column.kind === 'price') return currency.format(value / 100)
  if (column.kind === 'status' ) return states[value] ?? value
  return value
}
