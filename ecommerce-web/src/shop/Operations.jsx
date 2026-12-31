import { useState } from 'react'
import { api, money } from './client'
import { Orders } from './Shop'

export default function Operations({ run, refresh, revision, setNotice }) {
  const [admin, setAdmin] = useState('')
  const [reviews, setReviews] = useState([])
  const [products, setProducts] = useState([])
  const [inventory, setInventory] = useState({})
  const [query, setQuery] = useState('')
  const catalog = (secret, q = '') =>
    api('catalog', 'admin/products?q=' + encodeURIComponent(q), { admin: secret })
  const sales = (path, body) => api('orders', 'admin/' + path, { body, admin })
  if (!admin)
    return (
      <form
        className="shop-card shop-content shop-login"
        onSubmit={(e) => {
          e.preventDefault()
          const key = e.target.elements.secret.value
          run(async () => {
            setProducts(await catalog(key))
            setReviews(await api('orders', 'admin/reviews', { admin: key }))
            setAdmin(key)
          })
        }}
      >
        <h1>运营工作台</h1>
        <p>管理在售商品、库存、发货与退货验收。</p>
        <input type="password" name="secret" placeholder="运营密钥" autoComplete="off" required />
        <button className="primary">进入工作台</button>
      </form>
    )
  return (
    <>
      <div className="market-heading">
        <h1>商品与库存</h1>
        <button className="secondary" onClick={() => setAdmin('')}>
          退出运营
        </button>
      </div>
      <details className="shop-card shop-content">
        <summary>上架新商品</summary>
        <form
          className="shop-form"
          onSubmit={(e) => {
            e.preventDefault()
            const form = e.target,
              v = Object.fromEntries(new FormData(form))
            const body = {
              title: v.title,
              category: v.category,
              brand: v.brand,
              spuCode: v.spuCode,
              status: 'ACTIVE',
              skus: [
                {
                  variant: v.variant,
                  skuCode: v.skuCode,
                  weightGrams: Number(v.weightGrams),
                  price: { listPriceCents: Number(v.price), unitPriceCents: Number(v.price) },
                },
              ],
            }
            run(async () => {
              await api('catalog', 'admin/products', { admin, body })
              form.reset()
              setQuery('')
              setProducts(await catalog(admin))
              setNotice('上架成功，请在下方录入库存。')
            })
          }}
        >
          {[
            ['title', '商品名称'],
            ['category', '类目'],
            ['brand', '品牌'],
            ['spuCode', 'SPU 编码'],
            ['skuCode', 'SKU 编码'],
            ['variant', '规格'],
          ].map(([k, v]) => (
            <input key={k} name={k} placeholder={v} required />
          ))}
          <input type="number" min="1" name="price" placeholder="价格（分）" required />
          <input type="number" min="0" name="weightGrams" placeholder="重量（克）" required />
          <button className="primary">上架</button>
        </form>
      </details>
      <form
        className="market-row pager"
        onSubmit={(e) => {
          e.preventDefault()
          run(async () => setProducts(await catalog(admin, query)))
        }}
      >
        <input
          placeholder="输入 SPU 或商品名称"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
        />
        <button className="secondary">查询商品</button>
      </form>
      <section className="shop-card shop-content">
        {products.map(({ product, skus }) => (
          <details key={product.productId}>
            <summary>
              {product.title} · {product.spuCode} ·{' '}
              {product.status === 'ACTIVE' ? '上架中' : '未上架'}
            </summary>
            <button
              className="secondary"
              onClick={() =>
                run(async () => {
                  await api('catalog', 'admin/products/' + product.productId + '/status', {
                    method: 'PUT',
                    admin,
                    body: {
                      version: product.version,
                      status: product.status === 'ACTIVE' ? 'ARCHIVED' : 'ACTIVE',
                    },
                  })
                  setProducts(await catalog(admin, query))
                })
              }
            >
              {product.status === 'ACTIVE' ? '下架' : '重新上架'}
            </button>
            {skus.map((s) => {
              const stock = inventory[s.skuId]
              return (
                <div className="variant" key={s.skuId}>
                  <p>
                    {s.skuCode} · {s.variant} · {money(s.unitPriceCents)}
                    {stock && '　可售 ' + stock.available + '　已占 ' + stock.reserved}
                  </p>
                  <form
                    className="market-row"
                    onSubmit={(e) => {
                      e.preventDefault()
                      const form = e.target
                      const input = form.elements
                      const body = {
                        skuId: s.skuId,
                        warehouseCode: 'MAIN',
                        delta: Number(input.delta.value),
                        reason: input.reason.value,
                        reorderPoint: stock?.reorderPoint || 0,
                      }
                      const fingerprint = JSON.stringify(body)
                      if (form.dataset.previous !== fingerprint) {
                        form.dataset.previous = fingerprint
                        form.dataset.key = crypto.randomUUID()
                      }
                      run(async () => {
                        const balance = await api('inventory', 'admin/stock', {
                          admin,
                          body,
                          key: form.dataset.key,
                        })
                        setInventory({ ...inventory, [s.skuId]: balance })
                        delete form.dataset.previous
                        form.reset()
                      })
                    }}
                  >
                    <button
                      type="button"
                      className="secondary"
                      onClick={() =>
                        run(async () => {
                          const result = await api('inventory', 'admin/stock/' + s.skuId, { admin })
                          setInventory({ ...inventory, [s.skuId]: result })
                        })
                      }
                    >
                      查询主仓
                    </button>
                    <input
                      name="delta"
                      type="number"
                      placeholder="增减数量，如 10 或 -2"
                      required
                    />
                    <input name="reason" placeholder="调整原因" required />
                    <button className="primary">调整库存</button>
                  </form>
                  <Promotion sku={s} {...{ admin, run, setNotice }} />
                </div>
              )
            })}
          </details>
        ))}
      </section>
      {reviews.length > 0 && (
        <section className="shop-card shop-content">
          <h2>待审核评价</h2>
          {reviews.map((r) => (
            <div className="market-row variant" key={r.reviewId}>
              <p>
                {r.rating} / 5　{r.body}
              </p>
              {[true, false].map((publish) => (
                <button
                  className="secondary"
                  key={String(publish)}
                  onClick={() =>
                    run(async () => {
                      await api('orders', 'admin/reviews/' + r.reviewId, {
                        admin,
                        method: 'PUT',
                        body: { publish },
                      })
                      setReviews(await sales('reviews'))
                    })
                  }
                >
                  {publish ? '发布' : '拒绝'}
                </button>
              ))}
            </div>
          ))}
        </section>
      )}
      <Orders me={sales} {...{ run, refresh, revision, setNotice }} admin />
    </>
  )
}

function Promotion({ sku, admin, run, setNotice }) {
  const [plans, setPlans] = useState([])
  const reload = async () =>
    setPlans(await api('catalog', 'admin/campaigns?skuId=' + sku.skuId, { admin }))
  return (
    <details
      onToggle={(e) => {
        if (e.currentTarget.open) run(reload)
      }}
    >
      <summary>限时促销</summary>
      <form
        className="market-row"
        onSubmit={(e) => {
          e.preventDefault()
          const form = e.target
          const fields = Object.fromEntries(new FormData(form))
          const body = {
            skuId: sku.skuId,
            campaignCode: fields.code,
            title: fields.title,
            promoPriceCents: Number(fields.price),
            startsAt: new Date(fields.start).getTime(),
            endsAt: new Date(fields.end).getTime(),
          }
          run(async () => {
            await api('catalog', 'admin/campaigns', { admin, body })
            form.reset()
            await reload()
            setNotice('促销计划已保存。')
          })
        }}
      >
        <input name="title" placeholder="活动名称" required />
        <input name="code" placeholder="活动编码" required />
        <input
          type="number"
          min={1}
          max={sku.unitPriceCents - 1}
          name="price"
          placeholder="促销价（分）"
          required
        />
        <label>
          开始　
          <input type="datetime-local" name="start" required />
        </label>
        <label>
          结束　
          <input type="datetime-local" name="end" required />
        </label>
        <button className="primary">保存活动</button>
      </form>
      {plans.map((c) => (
        <div key={c.campaignId} className="market-between variant">
          <span>
            {c.title} · {money(c.promoPriceCents)} · {new Date(c.startsAt).toLocaleString()} 至{' '}
            {new Date(c.endsAt).toLocaleString()}
          </span>
          {c.cancelledAt ? (
            <small>已取消</small>
          ) : (
            <button
              className="secondary"
              onClick={() =>
                run(async () => {
                  await api('catalog', 'admin/campaigns/' + c.campaignId, {
                    admin,
                    method: 'DELETE',
                  })
                  await reload()
                })
              }
            >
              取消活动
            </button>
          )}
        </div>
      ))}
    </details>
  )
}
