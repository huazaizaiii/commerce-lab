import { useEffect, useState } from 'react'
import {
  ArrowRight,
  CalendarDays,
  RefreshCw,
  Wallet,
  ShoppingBag,
  ChartNoAxesCombined,
  PackageOpen,
  TriangleAlert,
} from 'lucide-react'
import { tabs } from './resources'

const colors = ['#089779', '#5185eb', '#9571e8', '#f4ab43', '#f17a72', '#91a5b8']
const money = (n) =>
  '¥' + (n / 100).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const dateLabel = (d) => [d.getMonth() + 1, d.getDate()].map((v) => String(v).padStart(2, '0')).join('/')
const metrics = [
  ['订单金额', Wallet, money],
  ['订单数量', ShoppingBag, String],
  ['平均客单价', ChartNoAxesCombined, money],
  ['商品销量', PackageOpen, String],
]
function totals(rows) {
  const priced = rows.filter((r) => r.totalCents != null)
  const amount = priced.reduce((n, r) => n + r.totalCents, 0)
  return [amount, rows.length, amount / (priced.length || 1), rows.reduce((n, r) => n + r.quantity, 0)]
}
function Line({ values, labels, color, index }) {
  const [hover, setHover] = useState(null)
  const max = Math.max(labels ? 400 : 1, ...values)
  const step = 10 ** Math.floor(Math.log10(max / 4))
  const ceiling = Math.ceil(max / 4 / step) * step * 4
  const points = values.map((v, i) => [(600 * i) / (values.length - 1), 180 - (178 * v) / ceiling])
  const path = points.reduce((d, [x, y], i) => {
    if (!i) return 'M0 ' + y
    const [a, b] = points[i - 1]
    const mid = (a + x) / 2
    return d + ' C' + mid + ' ' + b + ' ' + mid + ' ' + y + ' ' + x + ' ' + y
  }, '')
  const id = labels ? 'trend' : 'mini' + index
  const active = labels && points[hover]
  return (
    <div
      className={labels ? 'plot' : 'spark'}
      onMouseLeave={() => setHover(null)}
      onMouseMove={
        labels
          ? (e) => {
              const rect = e.currentTarget.getBoundingClientRect()
              setHover(Math.round(((e.clientX - rect.left) / rect.width) * (values.length - 1)))
            }
          : undefined
      }
    >
      {labels &&
        [0, 1, 2, 3, 4].map((i) => (
          <span className="tick" key={i} style={{ top: i * 25 + '%' }}>
            {((ceiling * (4 - i)) / 400).toLocaleString()}
          </span>
        ))}
      <svg viewBox="0 0 600 180" preserveAspectRatio="none" width="100%" height="100%">
        <defs>
          <linearGradient id={id} x2="0" y2="1">
            <stop stopColor={color} stopOpacity=".23" />
            <stop offset="100%" stopColor={color} stopOpacity=".01" />
          </linearGradient>
        </defs>
        {labels &&
          [0, 45, 90, 135, 180].map((y) => (
            <path key={y} d={'M0 ' + y + 'h600'} stroke="#dfe6eb" strokeDasharray="4 4" />
          ))}
        <path d={path + ' L600 180H0Z'} fill={'url(#' + id + ')'} />
        <path
          d={path}
          fill="none"
          stroke={color}
          strokeWidth={labels ? 2.6 : 1.7}
          vectorEffect="non-scaling-stroke"
        />
        {active && <path d={'M' + active[0] + ' 0v180'} stroke={color} strokeDasharray="4 4" />}
      </svg>
      {labels &&
        points.map(([x, y], i) => (
          <div
            key={i}
            style={{ left: x / 6 + '%', top: y / 1.8 + '%' }}
            className={labels.length <= 14 || i === hover ? 'point' : ''}
          />
        ))}
      {labels &&
        labels.map(
          (label, i) =>
            ((i % Math.ceil(labels.length / 7) === 0 && i < labels.length - Math.ceil(labels.length / 7)) || i === labels.length - 1) && (
              <small key={i} style={{ left: points[i][0] / 6 + '%' }}>
                {label}
              </small>
            ),
        )}
      {active && (
        <b className="tip" style={{ left: Math.min(76, active[0] / 6) + '%' }}>
          {labels[hover]} · {money(values[hover])}
        </b>
      )}
    </div>
  )
}
function Categories({ products }) {
  const counts = new Map()
  products.forEach((p) => counts.set(p.category || '未分类', (counts.get(p.category || '未分类') || 0) + 1))
  const parts = [...counts].sort((a, b) => b[1] - a[1])
  if (parts.length > 6) parts.push(['其他分类', parts.splice(5).reduce((n, p) => n + p[1], 0)])
  let offset = 0
  const stops = parts.map(([, n], i) => {
    const start = offset
    offset += (100 * n) / products.length
    return (
      colors[i] +
      ' ' +
      start +
      '% ' +
      (offset - Math.min(0.45, (offset - start) / 4)) +
      '%, white 0 ' +
      offset +
      '%'
    )
  })
  return (
    <article>
      <h2>商品分类分布</h2>
      <div className="categories">
        <div
          className="ring"
          style={{ background: stops.length ? 'conic-gradient(' + stops.join(',') + ')' : '#edf1f4' }}
        >
          <div>
            <strong>{products.length}</strong>商品总数
          </div>
        </div>
        <div>
          {parts.map(([name, n], i) => (
            <div className="legend" key={i}>
              <i style={{ background: colors[i] }} />
              {name}
              <b>{Math.round((100 * n) / products.length)}%</b>
            </div>
          ))}
        </div>
      </div>
    </article>
  )
}

export default function Overview({ api, go, view }) {
  const [days, setDays] = useState(14)
  const [data, setData] = useState(null)
  const [revision, setRevision] = useState(0)
  const [failed, setFailed] = useState([])
  useEffect(() => {
    const controller = new AbortController()
    setFailed([])
    setData(null)
    Promise.allSettled(tabs.map((t) => api(t.path + '?limit=100', { signal: controller.signal }))).then(
      (results) => {
        if (controller.signal.aborted) return
        setFailed(tabs.filter((_, i) => results[i].status === 'rejected').map((t) => t.label))
        setData(results.map((r) => r.value ?? []))
      },
    )
    return () => controller.abort()
  }, [revision, api])
  const [products, orders, inventory] = data || [[], [], []]
  const dates = Array.from({ length: days * 2 + 1 }, (_, i) => {
    const d = new Date()
    d.setHours(0, 0, 0, 0)
    d.setDate(d.getDate() + i - days * 2 + 1)
    return d
  })
  const between = (a, b) => orders.filter((r) => r.createdAt >= dates[a] && r.createdAt < dates[b])
  const current = totals(between(days, days * 2))
  const previous = totals(between(0, days))
  const daily = dates.slice(days, -1).map((_, i) => totals(between(i + days, i + days + 1)))
  const low = inventory.filter((r) => r.lowStock).sort((a, b) => a.quantity - b.quantity)
  const latest = [...orders].sort((a, b) => b.createdAt - a.createdAt).slice(0, 5)
  return (
    <>
      <div className="section-heading">
        <h1>经营概览</h1>
        <label className="secondary">
          <CalendarDays size={16} />
          <select aria-label="订单指标周期" value={days} onChange={(e) => setDays(+e.target.value)}>
            {[7, 14, 30].map((d) => (
              <option key={d} value={d}>
                近 {d} 天
              </option>
            ))}
          </select>
        </label>
        <button
          className="secondary refresh-button"
          title="刷新概览"
          onClick={() => setRevision(revision + 1)}
        >
          <RefreshCw size={16} />
        </button>
      </div>
      {failed.length > 0 && (
        <div className="dialog-error" role="alert">
          {failed.join('、')}服务暂不可用，请检查连接后刷新。
          {import.meta.env.DEV && <a href="?demo">体验演示数据</a>}
        </div>
      )}
      {!data ? (
        <article role="status">正在读取经营数据…</article>
      ) : (
        <>
          {!failed.includes('订单') && (
            <div className="metrics">
              {metrics.map(([name, Icon, format], i) => {
                const change = previous[i] ? (current[i] / previous[i] - 1) * 100 : null
                return (
                  <article key={name} style={{ '--accent': colors[i] }}>
                    <div className="metric-title">
                      <span>
                        <Icon size={18} />
                      </span>
                      {name}
                    </div>
                    <strong>{format(current[i])}</strong>
                    <div className="compare">
                      较前 {days} 天{' '}
                      <b style={{ color: change < 0 ? '#dc5757' : '#008866' }}>
                        {change == null
                          ? '—'
                          : (change < 0 ? '↓ ' : '↑ ') + Math.abs(change).toFixed(1) + '%'}
                      </b>
                    </div>
                    <Line values={daily.map((d) => d[i])} color={colors[i]} index={i} />
                  </article>
                )
              })}
            </div>
          )}
          <div className="grid">
            {failed.includes('订单') ? (
              <article>订单趋势暂不可用</article>
            ) : (
              <article>
                <h2>
                  订单金额趋势<span className="unit">单位：元</span>
                </h2>
                <Line
                  values={daily.map((d) => d[0])}
                  labels={dates.slice(days, -1).map(dateLabel)}
                  color={colors[0]}
                />
              </article>
            )}
            {failed.includes('商品') ? (
              <article>商品分类暂不可用</article>
            ) : (
              <Categories products={products} />
            )}
            <article>
              <h2>
                最新订单
                <button onClick={() => go(1)}>
                  查看全部 <ArrowRight size={14} />
                </button>
              </h2>
              <div className="table-scroll">
                <table>
                  <thead>
                    <tr>
                      {['订单编号', '商品名称', '订单金额', '状态'].map((t) => (
                        <th key={t}>{t}</th>
                      ))}
                    </tr>
                  </thead>
                  <tbody>
                    {latest.map((r) => (
                      <tr key={r.id}>
                        <td>
                          <button className="id-button" onClick={() => view(1, r.id)}>
                            #{r.id}
                          </button>
                        </td>
                        <td>{r.productName || '#' + r.productId}</td>
                        <td>{r.totalCents == null ? '未定价' : money(r.totalCents)}</td>
                        <td>
                          <span className="status">
                            <span />
                            待处理
                          </span>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              {!latest.length && <p>{failed.includes('订单') ? '订单暂不可用' : '暂无订单'}</p>}
            </article>
            <article>
              <h2>
                库存预警 {!failed.includes('库存') && <em>{low.length}</em>}
                <button onClick={() => go(2, '需补货')}>
                  查看全部 <ArrowRight size={14} />
                </button>
              </h2>
              {low.slice(0, 5).map((r) => (
                <button className="warning" key={r.productId} onClick={() => view(2, r.productId)}>
                  <TriangleAlert size={17} />
                  {products.find((p) => p.id === r.productId)?.name || '商品 #' + r.productId}
                  <b>{r.quantity ? '剩余 ' + r.quantity + ' 件' : '已缺货'}</b>
                </button>
              ))}
              {!low.length && <p>{failed.includes('库存') ? '库存暂不可用' : '暂无补货提醒'}</p>}
            </article>
          </div>
          <footer>
            各模块最多统计 100
            条记录。金额及客单价按已定价订单计算，销量按下单数量统计。分类、最新订单和库存不受日期筛选影响。
          </footer>
        </>
      )}
    </>
  )
}
