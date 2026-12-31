import { useEffect, useState } from 'react'
import {
  ArrowRight,
  Box,
  Coffee,
  Layers3,
  Leaf,
  Package,
  RefreshCw,
  ShoppingBag,
  Store,
  Truck,
  UserRound,
} from 'lucide-react'
import { api, money, states } from './client'
import Operations from './Operations'
import './shop.css'

const links = [
  ['browse', '商品', Store],
  ['cart', '购物车', ShoppingBag],
  ['orders', '我的订单', Package],
  ['ops', '运营', Truck],
]
const drawings = [Coffee, Leaf, Box]

export default function Shop() {
  const [page, setPage] = useState('browse')
  const [account, setAccount] = useState(null)
  const [cart, setCart] = useState([])
  const [notice, setNotice] = useState('')
  const [busy, setBusy] = useState(false)
  const [revision, setRevision] = useState(0)
  const token = account?.token
  const refresh = () => setRevision((n) => n + 1)
  const navigate = (next) => {
    setNotice('')
    setPage(!token && ['cart', 'orders'].includes(next) ? 'account' : next)
  }
  async function run(action) {
    if (busy) return
    setBusy(true)
    setNotice('')
    try {
      await action()
    } catch (err) {
      setNotice(err.message)
    } finally {
      setBusy(false)
    }
  }
  const me = (path, body, extra) => api('orders', 'me/' + path, { token, body, ...extra })
  const user = (path, body, extra) => api('customers', 'me/' + path, { token, body, ...extra })
  useEffect(() => {
    let alive = true
    if (token)
      me('cart')
        .then((value) => {
          if (alive) setCart(value)
        })
        .catch((e) => setNotice(e.message))
    else setCart([])
    return () => {
      alive = false
    }
  }, [token, revision])
  async function change(skuId, quantity, selected = true) {
    if (!token) return navigate('account')
    if (quantity > 0) await me('cart/' + skuId, { quantity, selected }, { method: 'PUT' })
    else await me('cart/' + skuId, undefined, { method: 'DELETE' })
    setCart(await me('cart'))
  }
  const shared = { run, me, user, refresh, revision, navigate, cart, change, setNotice }
  return (
    <div className="market">
      <header>
        <div className="market-width market-row">
          <a href="/shop" className="market-logo">
            <Layers3 /> Commerce Lab
          </a>
          <div className="market-nav">
            {links.map(([key, label, Icon]) => (
              <button
                key={key}
                aria-current={page === key ? 'page' : undefined}
                onClick={() => navigate(key)}
              >
                <Icon size={16} />
                {label}
                {key === 'cart' &&
                  cart.length > 0 &&
                  ' · ' + cart.reduce((a, x) => a + x.quantity, 0)}
              </button>
            ))}
          </div>
          <button className="secondary" onClick={() => navigate('account')}>
            <UserRound size={16} />
            {account?.customer.displayName || '登录 / 注册'}
          </button>
        </div>
      </header>
      <main className="market-width">
        {notice && (
          <div className="market-note" role="status">
            {notice}
            <button onClick={() => setNotice('')}>关闭</button>
          </div>
        )}
        <fieldset disabled={busy} aria-busy={busy}>
          {page === 'browse' && <Browse {...shared} signedIn={!!token} />}
          {page === 'account' && <Account {...shared} account={account} setAccount={setAccount} />}
          {page === 'cart' && <Basket {...shared} />}
          {page === 'orders' && <Orders {...shared} />}
          {page === 'ops' && <Operations {...shared} />}
        </fieldset>
      </main>
      <footer className="market-width">
        <span>Commerce Lab · 自营商城</span>
        <a href="/">实验管理台 ↗</a>
      </footer>
    </div>
  )
}

function Browse({ run, cart, change, setNotice, signedIn }) {
  const [reviews, setReviews] = useState({})
  const [products, setProducts] = useState(null)
  const [query, setQuery] = useState('')
  const [page, setPage] = useState(0)
  useEffect(() => {
    let alive = true
    api('catalog', 'shop/products?q=' + encodeURIComponent(query) + '&page=' + page)
      .then((result) => {
        if (alive) setProducts(result)
      })
      .catch((e) => setNotice(e.message))
    return () => {
      alive = false
    }
  }, [page, query])
  return (
    <>
      <div className="market-heading">
        <h1>全部商品</h1>
        <form
          className="market-row"
          onSubmit={(e) => {
            e.preventDefault()
            setQuery(e.target.elements.q.value)
            setPage(0)
          }}
        >
          <input name="q" placeholder="搜索商品、类目或品牌" aria-label="关键词" />
          <button className="secondary">搜索</button>
        </form>
      </div>
      {!products ? (
        <p>加载中…</p>
      ) : (
        !products.length && <p>暂无商品，请尝试其他关键词或前往运营页上架商品。</p>
      )}
      <div className="product-grid">
        {products?.map(({ product: p, skus }, i) => {
          const Icon = drawings[i % drawings.length]
          return (
            <article key={p.productId} className="shop-card">
              <div className={'product-art tone-' + (i % 3)}>
                {p.imageUrl ? (
                  <img src={p.imageUrl} alt={p.title} referrerPolicy="no-referrer" />
                ) : (
                  <Icon size={68} strokeWidth={1.25} />
                )}
                <span>{p.category}</span>
              </div>
              <div className="shop-content">
                <small>
                  {p.brand} · {p.spuCode}
                </small>
                <h2>{p.title}</h2>
                {p.description && <p>{p.description}</p>}
                {!skus.length && <p>暂无可售规格</p>}
                {skus.map((s) => (
                  <div key={s.skuId} className="market-between variant">
                    <div>
                      {s.variant}
                      <div className="price">
                        {money(s.unitPriceCents)} {s.campaignId && <small>限时价 </small>}
                        {s.listPriceCents > s.unitPriceCents && (
                          <del>{money(s.listPriceCents)}</del>
                        )}
                      </div>
                    </div>
                    <button
                      className="primary"
                      onClick={() =>
                        run(async () => {
                          await change(
                            s.skuId,
                            (cart.find((item) => item.skuId === s.skuId)?.quantity || 0) + 1,
                          )
                          if (signedIn) setNotice(p.title + ' · ' + s.variant + ' 已加入购物车')
                        })
                      }
                    >
                      <ShoppingBag size={15} /> 加购
                    </button>
                  </div>
                ))}
                <details
                  onToggle={(e) => {
                    if (e.currentTarget.open)
                      run(async () => {
                        const list = await api('orders', 'shop/reviews/' + p.productId)
                        setReviews((old) => ({ ...old, [p.productId]: list }))
                      })
                  }}
                >
                  <summary>已购评价</summary>
                  {reviews[p.productId]?.map((r) => (
                    <p key={r.reviewId}>
                      {r.rating} / 5　{r.body}
                    </p>
                  ))}
                  {reviews[p.productId]?.length === 0 && <small>暂无公开评价</small>}
                </details>
              </div>
            </article>
          )
        })}
      </div>
      <div className="market-row pager">
        {page > 0 && (
          <button className="secondary" onClick={() => setPage(page - 1)}>
            上一页
          </button>
        )}
        {products?.length === 24 && (
          <button className="secondary" onClick={() => setPage(page + 1)}>
            下一页
          </button>
        )}
      </div>
    </>
  )
}

function Account({ account, setAccount, user, run, navigate, setNotice }) {
  const [signup, setSignup] = useState(false)
  const [messages, setMessages] = useState([])
  useEffect(() => {
    if (account)
      user('inbox')
        .then(setMessages)
        .catch((e) => setNotice(e.message))
  }, [account])
  if (account)
    return (
      <>
        <div className="market-heading">
          <div>
            <h1>{account.customer.displayName}</h1>
            <p>{account.customer.email}</p>
          </div>
          <button
            className="secondary"
            onClick={() =>
              run(async () => {
                try {
                  await user('logout', {})
                } finally {
                  setAccount(null)
                  navigate('browse')
                }
              })
            }
          >
            退出登录
          </button>
        </div>
        <section className="shop-card shop-content">
          <h2>订单通知</h2>
          {!messages.length && <p>暂无消息</p>}
          {messages.map((m) => (
            <div className="market-between variant" key={m.messageId}>
              <div>
                <p>{m.subject}</p>
                <small>
                  {new Date(m.occurredAt).toLocaleString()} · {m.orderId}
                </small>
              </div>
              {!m.readAt && (
                <button
                  className="secondary"
                  onClick={() =>
                    run(async () => {
                      await user('inbox/' + m.messageId + '/read', undefined, { method: 'PUT' })
                      setMessages(await user('inbox'))
                    })
                  }
                >
                  标记已读
                </button>
              )}
            </div>
          ))}
        </section>
      </>
    )
  return (
    <form
      className="shop-card shop-content shop-login"
      onSubmit={(e) => {
        e.preventDefault()
        const body = Object.fromEntries(new FormData(e.target))
        run(async () => {
          setAccount(await api('customers', 'auth/' + (signup ? 'register' : 'login'), { body }))
          navigate('browse')
          setNotice('已登录，可以选购商品了。')
        })
      }}
    >
      <h1>{signup ? '创建账户' : '登录商城'}</h1>
      {signup && <input name="displayName" placeholder="昵称" required maxLength={40} />}
      <input type="email" name="email" placeholder="邮箱" autoComplete="email" required />
      <input
        type="password"
        name="password"
        placeholder="密码，至少 12 位"
        minLength={12}
        required
        autoComplete={signup ? 'new-password' : 'current-password'}
      />
      <button className="primary">
        {signup ? '注册并登录' : '登录'}
        <ArrowRight size={16} />
      </button>
      <button type="button" className="secondary" onClick={() => setSignup(!signup)}>
        {signup ? '已有账户，去登录' : '没有账户，去注册'}
      </button>
    </form>
  )
}

function Basket({ me, user, run, navigate, refresh, cart, change, setNotice }) {
  const [addresses, setAddresses] = useState([])
  const [address, setAddress] = useState('')
  const [adding, setAdding] = useState(false)
  const [quote, setQuote] = useState(null)
  const [skus, setSkus] = useState({})
  useEffect(() => {
    user('addresses')
      .then((list) => {
        setAddresses(list)
        setAddress(list[0]?.addressId || '')
      })
      .catch((e) => setNotice(e.message))
  }, [])
  useEffect(() => {
    setQuote(null)
    if (cart.length)
      api('catalog', 'shop/skus', { body: cart.map((i) => i.skuId) })
        .then((list) => setSkus(Object.fromEntries(list.map((s) => [s.skuId, s]))))
        .catch((e) => setNotice(e.message))
  }, [cart])
  if (!cart.length)
    return (
      <div className="market-heading">
        <h1>购物车为空</h1>
        <button className="primary" onClick={() => navigate('browse')}>
          选购商品
        </button>
      </div>
    )
  return (
    <>
      <div className="market-heading">
        <h1>购物车</h1>
      </div>
      <div className="shop-columns">
        <section className="shop-card shop-content">
          {cart.map((i) => {
            const sku = skus[i.skuId]
            return (
              <div className="market-between variant" key={i.skuId}>
                <label>
                  <input
                    type="checkbox"
                    checked={i.selected}
                    onChange={() => run(() => change(i.skuId, i.quantity, !i.selected))}
                  />
                  {sku ? sku.title + ' · ' + sku.variant : '商品不可用'}{' '}
                  {sku && money(sku.unitPriceCents)}
                </label>
                <div className="market-row">
                  <button
                    className="secondary"
                    onClick={() => run(() => change(i.skuId, i.quantity - 1, i.selected))}
                  >
                    {i.quantity === 1 ? '移除' : '−'}
                  </button>
                  {i.quantity}
                  <button
                    className="secondary"
                    onClick={() => run(() => change(i.skuId, i.quantity + 1, i.selected))}
                  >
                    +
                  </button>
                </div>
              </div>
            )
          })}
        </section>
        <section className="shop-card shop-content">
          <h2>收货地址</h2>
          {addresses.map((a) => (
            <label key={a.addressId}>
              <input
                type="radio"
                checked={address === a.addressId}
                onChange={() => {
                  setAddress(a.addressId)
                  setQuote(null)
                }}
              />
              {a.recipient} · {a.phone} · {a.province}
              {a.city}
              {a.district}
              {a.street}
            </label>
          ))}
          {!addresses.length || adding ? (
            <form
              className="shop-form"
              onSubmit={(e) => {
                e.preventDefault()
                const body = { ...Object.fromEntries(new FormData(e.target)), countryCode: 'CN' }
                run(async () => {
                  const a = await user('addresses', body)
                  setAddresses([...addresses, a])
                  setAddress(a.addressId)
                  setAdding(false)
                  setQuote(null)
                })
              }}
            >
              {[
                ['recipient', '收货人'],
                ['phone', '联系电话'],
                ['province', '省份'],
                ['city', '城市'],
                ['district', '区县'],
                ['street', '街道与门牌号'],
              ].map(([k, v]) => (
                <input key={k} name={k} placeholder={v} required />
              ))}
              <button className="secondary">保存地址</button>
            </form>
          ) : (
            <button className="secondary" onClick={() => setAdding(true)}>
              新增地址
            </button>
          )}
          <button
            className="primary"
            disabled={!address || !cart.some((i) => i.selected)}
            onClick={() => run(async () => setQuote(await me('quotes', { addressId: address })))}
          >
            确认结账金额
          </button>
          {quote && (
            <>
              <h2>核对订单</h2>
              {quote.lines.map((l) => (
                <p key={l.skuId}>
                  {l.title} · {l.variant} × {l.quantity}　{money(l.totalCents)}
                </p>
              ))}
              <p>
                已优惠 {money(quote.amount.discountCents)}　运费 {money(quote.amount.freightCents)}
              </p>
              <button
                className="primary"
                onClick={() =>
                  run(async () => {
                    const detail = await me(
                      'orders',
                      { quoteId: quote.quoteId },
                      { key: quote.quoteId },
                    )
                    refresh()
                    navigate('orders')
                    setNotice(states[detail.order.status])
                  })
                }
              >
                提交订单 · {money(quote.amount.totalCents)}
              </button>
            </>
          )}
        </section>
      </div>
    </>
  )
}

export function Orders({ me, run, revision, refresh, setNotice, admin = false }) {
  const [mock, setMock] = useState(null)
  useEffect(() => {
    if (!admin)
      api('orders', 'shop/config')
        .then((c) => setMock(c.mockEnabled))
        .catch((e) => setNotice(e.message))
  }, [admin])
  const [orders, setOrders] = useState([])
  const [detail, setDetail] = useState(null)
  const [page, setPage] = useState(0)
  useEffect(() => {
    let active = true
    me('orders?page=' + page)
      .then((data) => {
        if (active) setOrders(data)
      })
      .catch((e) => setNotice(e.message))
    return () => {
      active = false
    }
  }, [revision, page])
  function action(id, op, body = {}) {
    run(async () => {
      const result = await me('orders/' + id + '/' + op, body)
      setDetail(result)
      refresh()
    })
  }
  return (
    <>
      <div className="market-heading">
        <h1>{admin ? '交易管理' : '我的订单'}</h1>
        <button
          className="secondary"
          onClick={() => {
            setDetail(null)
            refresh()
          }}
        >
          <RefreshCw size={15} /> 刷新
        </button>
      </div>
      {!orders.length && <p>暂无订单</p>}
      {orders.map((o) => {
        const id = o.orderId,
          status = o.status
        return (
          <section className="shop-card shop-content shop-order" key={id}>
            <div className="market-between">
              <strong>
                {states[status]} · {money(o.totalCents)}
              </strong>
              <small>{new Date(o.createdAt).toLocaleString()}</small>
            </div>
            <small>
              订单号 {id} {o.trackingNumber && ' · ' + o.carrier + ' ' + o.trackingNumber}
            </small>
            {detail?.order.orderId === id && (
              <>
                {detail.lines.map((l) => (
                  <p key={l.skuId}>
                    {l.title} · {l.variant} × {l.quantity}　{money(l.totalCents)}
                  </p>
                ))}
                <p>
                  {detail.address.recipient} · {detail.address.phone} · {detail.address.province}
                  {detail.address.city}
                  {detail.address.district}
                  {detail.address.street}
                </p>
                <small>{detail.events.map((e) => states[e.status]).join(' → ')}</small>
                {detail.afterSale && (
                  <p>
                    售后申请　{detail.afterSale.reason}　{detail.afterSale.decision}
                  </p>
                )}
              </>
            )}
            <div className="market-row">
              <button
                className="secondary"
                onClick={() =>
                  run(async () =>
                    setDetail(detail?.order.orderId === id ? null : await me('orders/' + id)),
                  )
                }
              >
                {detail?.order.orderId === id ? '收起' : '查看详情'}
              </button>
              {!admin && status === 'PENDING_PAYMENT' && (
                <>
                  {mock && (
                    <button className="primary" onClick={() => action(id, 'mock-pay')}>
                      模拟付款
                    </button>
                  )}
                  {mock === false && <small>当前环境未启用支付渠道</small>}
                  <button className="secondary" onClick={() => action(id, 'cancel')}>
                    取消订单
                  </button>
                </>
              )}
              {!admin && status === 'SHIPPED' && (
                <button className="primary" onClick={() => action(id, 'receive')}>
                  确认收货
                </button>
              )}
              {!admin && status === 'COMPLETED' && (
                <>
                  {detail?.order.orderId === id &&
                    detail.lines.map((l) => (
                      <form
                        className="market-row"
                        key={l.skuId}
                        onSubmit={(e) => {
                          e.preventDefault()
                          const form = e.target
                          const rating = Number(form.elements.rating.value),
                            body = form.elements.body.value
                          run(async () => {
                            await me('orders/' + id + '/reviews/' + l.skuId, { rating, body })
                            form.reset()
                            setNotice('评价已提交，等待审核。')
                          })
                        }}
                      >
                        <label>
                          {l.title} · {l.variant}　
                          <input
                            name="rating"
                            aria-label="评分"
                            type="number"
                            min="1"
                            max="5"
                            defaultValue="5"
                            required
                          />{' '}
                          分
                        </label>
                        <input required name="body" maxLength="1000" placeholder="商品评价" />
                        <button className="secondary">提交评价</button>
                      </form>
                    ))}
                  <form
                    className="market-row"
                    onSubmit={(e) => {
                      e.preventDefault()
                      action(id, 'returns', { reason: e.target.elements.reason.value })
                    }}
                  >
                    <input required name="reason" placeholder="退货原因" />
                    <button className="secondary">申请整单退货</button>
                  </form>
                </>
              )}
              {admin && status === 'PAID' && (
                <form
                  className="market-row"
                  onSubmit={(e) => {
                    e.preventDefault()
                    action(id, 'ship', Object.fromEntries(new FormData(e.target)))
                  }}
                >
                  <input name="carrier" placeholder="承运商代码" required />
                  <input name="trackingNumber" placeholder="运单号" required />
                  <button className="primary">确认发货</button>
                </form>
              )}
              {admin && status === 'RETURN_REQUESTED' && (
                <form
                  className="market-row"
                  onSubmit={(e) => {
                    e.preventDefault()
                    action(id, 'inspection', {
                      decision: e.target.elements.decision.value,
                      receivedAndResellable: e.nativeEvent.submitter.value === 'accept',
                    })
                  }}
                >
                  <input name="decision" placeholder="验收意见" required />
                  <button value="accept" className="primary">
                    已验收，可入库退款
                  </button>
                  <button value="reject" className="secondary">
                    拒绝
                  </button>
                </form>
              )}
            </div>
          </section>
        )
      })}
      <div className="market-row">
        {page > 0 && (
          <button className="secondary" onClick={() => setPage(page - 1)}>
            上一页
          </button>
        )}
        {orders.length === 30 && (
          <button className="secondary" onClick={() => setPage(page + 1)}>
            下一页
          </button>
        )}
      </div>
    </>
  )
}
