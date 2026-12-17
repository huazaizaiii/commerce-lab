// Run only against a disposable lab. Uses the actual management UI's form and HTTP code.
import assert from 'node:assert/strict'
import { tabs, formPayload, fieldValue } from '../../ecommerce-web/src/resources.js'
import { request } from '../../ecommerce-web/src/api.js'

const origin = process.argv[2]
assert.ok(origin, 'Pass a disposable ecommerce-web URL')
const http = globalThis.fetch
globalThis.fetch = async (path, options) => {
  const start = performance.now()
  const response = await http(new URL(path, origin), options)
  const elapsed = performance.now() - start
  console.log(options.method, path, response.status, elapsed.toFixed(1), 'ms')
  assert.ok(elapsed >= 19, 'Expected the default 20ms API delay')
  return response
}

const productId = String(Date.now())
const forms = {
  catalog: { name: '咖啡', priceCents: '39.01', brand: '实验', category: '饮品', description: '样品' },
  orders: { userId: '1', productId, quantity: '2', unitPriceCents: '39.01', productName: '咖啡', note: '样品' },
  inventory: { productId, quantity: '5', reservedQuantity: '2', reorderPoint: '6' },
}
const edits = {
  catalog: { status: 'ARCHIVED', brand: '' },
  orders: { unitPriceCents: '' },
  inventory: { quantity: '10' },
}
for (const tab of tabs) {
  const values = row => Object.fromEntries(tab.fields.map(f => [f.key, fieldValue(f, row)]))
  const body = formPayload(tab, { ...values(), ...forms[tab.key] })
  const row = await request(tab.path, { method: 'POST', body })
  const path = tab.path + '/' + row[tab.id]
  try {
    for (const {key} of [...tab.columns, ...tab.details]) assert.ok(key in row, key)
    assert.deepEqual(await request(path), row)
    const list = await request(tab.path + '?limit=100')
    assert.deepEqual(list.find(item => item[tab.id] === row[tab.id]), row)
    const put = { method: 'PUT', body: formPayload(tab, { ...values(row), ...edits[tab.key] }, row) }
    const updated = await request(path, put)
    if (tab.key === 'catalog') {
      assert.equal(row.priceCents, 3901)
      assert.equal(updated.status, 'ARCHIVED')
      assert.equal(updated.brand, '')
    } else if (tab.key === 'orders') {
      assert.equal(row.totalCents, 7802)
      assert.ok(row.createdAt > 0)
      assert.equal(updated.totalCents, null)
    } else {
      assert.equal(updated.onHand, 12)
      assert.equal(updated.lowStock, false)
      assert.equal(updated.version, row.version + 1)
      await assert.rejects(request(path, put), { status: 409 })
    }
    assert.deepEqual(await request(path), updated)
  } finally {
    await request(path, { method: 'DELETE' })
  }
  await assert.rejects(request(path), { status: 404 })
}
