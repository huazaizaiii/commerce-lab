export const money = (value) => '¥' + (value / 100).toFixed(2)
export const states = {
  RESERVING: '预占库存中',
  REJECTED: '库存不足或预占过期',
  PENDING_PAYMENT: '待支付',
  CANCELLING: '正在取消',
  CANCELLED: '已取消',
  CHARGING: '支付处理中',
  CONFIRMING: '正在确认库存',
  ALLOCATING: '分配仓库中',
  PAID: '待发货',
  DISPATCHING: '正在发货',
  DEDUCTING: '正在出库',
  SHIPPED: '已发货',
  RECEIVING: '确认收货中',
  COMPLETED: '已完成',
  RETURN_REQUESTED: '待退货验收',
  RESTOCKING: '退货入库中',
  REFUNDING: '退款中',
  REFUNDED: '已退款',
}

export async function api(service, route, { body, method, token, admin, key } = {}) {
  const headers = { 'Content-Type': 'application/json' }
  if (token) headers.Authorization = 'Bearer ' + token
  if (admin) headers['X-Admin-Key'] = admin
  if (key) headers['Idempotency-Key'] = key
  const response = await fetch('/api/' + service + '/v2/' + route, {
    headers,
    method: method || (body ? 'POST' : 'GET'),
    body: body && JSON.stringify(body),
  })
  const raw = await response.text()
  const data =
    raw && response.headers.get('content-type')?.includes('json') ? JSON.parse(raw) : null
  if (!response.ok)
    throw Error(data?.detail || '服务暂不可用，请刷新后重试（' + response.status + '）')
  return data
}
