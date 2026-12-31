import { useEffect, useRef, useState } from 'react'
import {
  LayoutDashboard,
  Download,
  ArrowUpDown,
  ArrowLeft,
  Check,
  CircleAlert,
  Layers3,
  Pencil,
  Plus,
  RefreshCw,
  Search,
  Trash2,
  X,
} from 'lucide-react'
import { request } from './api.js'
import { displayValue, fieldValue, formPayload, tabs } from './resources.js'

import Overview from './Overview'

export default function App({ api }) {
  const [page, setPage] = useState({ index: -1 })
  const go = (index, filter = '') => setPage({ index, filter })
  const view = (index, id) => setPage({ index, id })
  const tab = tabs[page.index]
  return (
    <>
      <header className="site-header">
        <div className="shell header-inner">
          <div className="brand">
            <div className="brand-icon">
              <Layers3 size={23} />
            </div>
            Commerce Lab
          </div>
          <nav>
            {[{ icon: LayoutDashboard, label: '经营概览' }, ...tabs].map(({ icon: Icon, label }, i) => (
              <button
                key={label}
                aria-current={page.index === i - 1 ? 'page' : undefined}
                onClick={() => go(i - 1)}
              >
                <Icon size={17} />
                {label}
                {i ? '管理' : ''}
              </button>
            ))}
          </nav>
          {api !== request && (
            <a className="demo" href="?" title="刷新后恢复示例数据，点击退出演示">
              演示模式 · 退出
            </a>
          )}
          <a className="secondary" href="/shop">进入商城</a>
        </div>
      </header>
      <main className="shell">
        {tab ? (
          <ResourcePage key={tab.key} tab={tab} request={api} page={page} />
        ) : (
          <Overview api={api} go={go} view={view} />
        )}
      </main>
    </>
  )
}

function exportRows(tab, rows) {
  const cell = (value) => {
    const text = String(value)
    return '"' + (/^[\s]*[=+@-]/.test(text) ? "'" : '') + text.replaceAll('"', '""') + '"'
  }
  const lines = [
    tab.columns.map((c) => c.label),
    ...rows.map((row) =>
      tab.columns.map((c) =>
        c.kind === 'price' && row[c.key] != null
          ? (row[c.key] / 100).toFixed(2)
          : displayValue(c, row[c.key]),
      ),
    ),
  ]
  const csv = lines.map((line) => line.map(cell).join(',')).join('\r\n')
  const link = document.createElement('a')
  link.href = URL.createObjectURL(new Blob(['\ufeff', csv], { type: 'text/csv;charset=utf-8' }))
  link.download = tab.label + '列表.csv'
  link.click()
  setTimeout(() => URL.revokeObjectURL(link.href), 1000)
}

function ResourcePage({ tab, request, page }) {
  const [filter, setFilter] = useState(page.filter || '')
  const [sort, setSort] = useState({})
  const [number, setNumber] = useState(1)
  const [size, setSize] = useState(20)
  const [hasNext, setHasNext] = useState(false)
  const [count, setCount] = useState(null)
  const [countRetry, setCountRetry] = useState(0)
  const [rows, setRows] = useState([])
  const [exporting, setExporting] = useState(false)
  const [scope, setScope] = useState('page')
  const exportController = useRef(null)
  useEffect(() => () => exportController.current?.abort(), [])
  const [keyword, setKeyword] = useState('')
  const status = tab.columns.find((c) => c.kind === 'status')
  const states = { catalog: ['在售', '草稿', '已归档'], orders: ['待处理'], inventory: ['充足', '需补货'] }[
    tab.key
  ]
  const current = number
  const params = new URLSearchParams({
    keyword,
    state: filter,
    sort: sort.key || '',
    ascending: sort.dir === 1,
  }).toString()
  const endpoint = tab.path + '/page?' + params
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [searchError, setSearchError] = useState('')
  const [query, setQuery] = useState('')
  const [draft, setDraft] = useState('')
  const [revision, setRevision] = useState(0)
  const [modal, setModal] = useState(page.id ? { mode: 'view', id: page.id } : null)
  const [notice, setNotice] = useState('')
  const Icon = tab.icon

  useEffect(() => {
    const controller = new AbortController()
    setLoading(true)
    setError('')
    request(query ? `${tab.path}/${query}` : `${endpoint}&page=${number}&size=${size}`, {
      signal: controller.signal,
    })
      .then((result) => {
        if (controller.signal.aborted) return
        if (query) {
          const found = !filter || displayValue(status, result[status.key]) === filter
          setRows(found ? [result] : [])
          setHasNext(false)
          return
        }
        setHasNext(result.hasNext)
        setRows(result.items)
      })
      .catch((failure) => {
        if (controller.signal.aborted) return
        setHasNext(false)
        setRows([])
        if (!(query && failure.status === 404)) setError(failure.message)
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false)
      })
    return () => controller.abort()
  }, [query, revision, tab.path, endpoint, number, size, filter, status, request])

  const countEndpoint = tab.path + '/count?' + new URLSearchParams({ keyword, state: filter })
  const countKey = JSON.stringify([countEndpoint, revision, countRetry])
  const activeCount = count?.key === countKey ? count : null
  const total = query ? (loading || error ? null : rows.length) : activeCount?.total ?? null
  const countFailed = !query && activeCount?.failed
  const pages = total === null ? null : Math.ceil(total / size)

  useEffect(() => {
    if (query) return
    const controller = new AbortController()
    const timer = setTimeout(() => {
      controller.abort()
      setCount({ key: countKey, failed: true })
    }, 10000)
    request(countEndpoint, { signal: controller.signal })
      .then(({ total }) => {
        if (controller.signal.aborted) return
        if (!Number.isSafeInteger(total) || total < 0) throw new Error('总数无效')
        setCount({ key: countKey, total })
      })
      .catch(() => {
        if (!controller.signal.aborted) setCount({ key: countKey, failed: true })
      })
      .finally(() => clearTimeout(timer))
    return () => {
      clearTimeout(timer)
      controller.abort()
    }
  }, [query, request, countEndpoint, countKey])

  // After deleting the last row on a page, return to the last populated page.
  useEffect(() => {
    if (!query && !loading && !error && !rows.length && pages !== null && number > (pages || 1)) {
      setNumber(pages || 1)
    }
  }, [query, loading, error, rows, pages, number])

  async function download() {
    if (query || scope === 'page') return exportRows(tab, rows)
    if (!total) return
    if (
      !window.confirm(
        `将分 ${Math.ceil(total / 100).toLocaleString()} 次请求导出全部 ${total.toLocaleString()} 条记录。大批量导出可能占用较多内存，确定继续？`,
      )
    )
      return
    exportController.current = new AbortController()
    setExporting(true)
    try {
      const all = []
      for (let page = 1; all.length < total; page++) {
        const result = await request(endpoint + '&size=100&page=' + page, {
          signal: exportController.current.signal,
        })
        const expected = Math.min(100, total - all.length)
        if (result.items.length !== expected || result.hasNext !== (all.length + expected < total)) {
          throw new Error('记录已变化，请刷新列表后重新导出')
        }
        all.push(...result.items)
      }
      exportRows(tab, all)
    } catch (e) {
      if (e.name !== 'AbortError') setNotice('导出失败 · ' + e.message)
    } finally {
      setExporting(false)
    }
  }

  function search(event) {
    event.preventDefault()
    const term = draft.trim()
    const value = /^#?\d+$/.test(term) ? term.replace('#', '') : ''
    if (value && (!/^\d+$/.test(value) || !Number.isSafeInteger(Number(value)) || Number(value) < 1)) {
      setSearchError(`请输入有效的${tab.idLabel}`)
      return
    }
    setSearchError('')
    setNumber(1)
    setKeyword(value ? '' : term.toLowerCase())
    setQuery(value)
    setRevision((current) => current + 1)
  }

  function resetSearch() {
    setNumber(1)
    setKeyword('')
    setFilter('')
    setDraft('')
    setQuery('')
    setSearchError('')
  }

  function completed(message, creating) {
    setModal(null)
    setNotice(message)
    if (creating) resetSearch()
    setRevision((current) => current + 1)
  }

  return (
    <section id="resource-panel" aria-label={tab.label}>
      <div className="section-heading">
        <div className="section-title">
          <div className="section-icon">
            <Icon size={21} aria-hidden="true" />
          </div>
          <div>
            <h2>{tab.label}管理</h2>
            <p>{tab.description}</p>
          </div>
        </div>
        {exporting ? (
          <button className="secondary" onClick={() => exportController.current.abort()}>
            取消导出
          </button>
        ) : (
          <select
            className="secondary"
            aria-label="导出范围"
            value={scope}
            onChange={(e) => setScope(e.target.value)}
          >
            <option value="page">当前页</option>
            <option value="all">全部结果</option>
          </select>
        )}
        <button className="secondary" disabled={loading || exporting || !rows.length || (scope === 'all' && !total)} onClick={download}>
          <Download size={16} />
          {exporting ? '正在导出…' : '导出 CSV'}
        </button>
        <button className="primary" type="button" onClick={() => setModal({ mode: 'create' })}>
          <Plus size={17} aria-hidden="true" />
          新增{tab.label}
        </button>
      </div>

      {notice && (
        <div className="notice" role="status">
          <Check size={16} aria-hidden="true" />
          {notice}
          <button type="button" className="icon-button" aria-label="关闭提示" onClick={() => setNotice('')}>
            <X size={16} aria-hidden="true" />
          </button>
        </div>
      )}

      <div className="data-card">
        <div className="table-toolbar">
          <div className="table-title">
            <h3>{tab.label}列表</h3>
            {total !== null && <span className="record-count">{total} 条</span>}
          </div>
          <div className="table-controls">
            <select
              className="secondary"
              aria-label="筛选状态"
              value={filter}
              onChange={(e) => {
                setFilter(e.target.value)
                setNumber(1)
              }}
            >
              <option value="">全部状态</option>
              {states.map((v) => (
                <option key={v}>{v}</option>
              ))}
            </select>
            <form className="search" role="search" onSubmit={search} noValidate>
              <label className="search-box">
                <Search size={16} aria-hidden="true" />
                <span className="sr-only">{tab.idLabel}搜索</span>
                <input
                  type="text"
                  value={draft}
                  placeholder={`关键词或${tab.idLabel}`}
                  aria-invalid={Boolean(searchError)}
                  aria-describedby={searchError ? 'search-error' : undefined}
                  onChange={(event) => {
                    setDraft(event.target.value)
                    setSearchError('')
                  }}
                />
              </label>
              <button className="secondary search-submit" type="submit">
                查询
              </button>
            </form>
            <button
              className="secondary refresh-button"
              type="button"
              aria-label="刷新列表"
              title="刷新列表"
              onClick={() => setRevision((current) => current + 1)}
              disabled={loading}
            >
              <RefreshCw size={16} aria-hidden="true" />
            </button>
          </div>
        </div>
        {searchError && (
          <div id="search-error" className="search-error" role="alert">
            {searchError}
          </div>
        )}
        {(query || keyword || filter) && (
          <div className="filter-line">
            <button type="button" className="filter-chip" onClick={resetSearch} aria-label="清除查询条件">
              清除筛选 · {[query, keyword, filter].filter(Boolean).join(' / ')}
              <X size={13} aria-hidden="true" />
            </button>
          </div>
        )}
        <div className="table-scroll" aria-busy={loading}>
          <table>
            <thead>
              <tr>
                {tab.columns.map((column) => (
                  <th
                    scope="col"
                    key={column.key}
                    aria-sort={
                      sort.key === column.key ? (sort.dir === 1 ? 'ascending' : 'descending') : 'none'
                    }
                  >
                    <button
                      className="sort"
                      onClick={() => {
                        setNumber(1)
                        setSort({ key: column.key, dir: sort.key === column.key ? -sort.dir : 1 })
                      }}
                    >
                      {column.label}
                      {sort.key === column.key ? sort.dir === 1 ? ' ↑' : ' ↓' : <ArrowUpDown size={12} />}
                    </button>
                  </th>
                ))}
                <th scope="col" className="actions">
                  操作
                </th>
              </tr>
            </thead>
            <tbody>
              {loading || error || !rows.length ? (
                <tr>
                  <td colSpan={tab.columns.length + 1}>
                    <TableMessage
                      tab={tab}
                      loading={loading}
                      error={error}
                      query={query || keyword || filter}
                      refresh={() => setRevision((current) => current + 1)}
                    />
                  </td>
                </tr>
              ) : (
                rows.map((row) => (
                  <tr key={row[tab.id]}>
                    {tab.columns.map((column) => (
                      <td key={column.key}>
                        {column.kind === 'id' ? (
                          <button
                            className="id-button"
                            type="button"
                            onClick={() => setModal({ mode: 'view', id: row[tab.id] })}
                          >
                            #{row[column.key]}
                          </button>
                        ) : (
                          <FieldDisplay column={column} row={row} />
                        )}
                      </td>
                    ))}
                    <td className="actions">
                      <div className="row-actions">
                        <button
                          type="button"
                          className="icon-button"
                          title="编辑"
                          aria-label={`编辑${tab.label} ${row[tab.id]}`}
                          onClick={() => setModal({ mode: 'edit', id: row[tab.id] })}
                        >
                          <Pencil size={16} aria-hidden="true" />
                        </button>
                        <button
                          type="button"
                          className="icon-button danger-text"
                          title="删除"
                          aria-label={`删除${tab.label} ${row[tab.id]}`}
                          onClick={() => setModal({ mode: 'delete', id: row[tab.id] })}
                        >
                          <Trash2 size={16} aria-hidden="true" />
                        </button>
                      </div>
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
        <div className="table-footer">
          <span aria-live="polite">
            {query && (loading || error) ? (
              loading ? '加载中…' : '查询失败'
            ) : countFailed ? (
              <>
                第 {current} 页 · 总数加载失败{' '}
                <button className="secondary" onClick={() => setCountRetry((n) => n + 1)}>
                  重试总数
                </button>
              </>
            ) : total === null ? (
              `第 ${current} 页 · 总数统计中…`
            ) : pages === 0 ? (
              '共 0 条 · 共 0 页'
            ) : (
              `共 ${total.toLocaleString()} 条 · 第 ${current.toLocaleString()} 页 · 共 ${pages.toLocaleString()} 页`
            )}
          </span>
          <div className="pager">
            <select
              aria-label="每页条数"
              value={size}
              onChange={(e) => {
                setSize(+e.target.value)
                setNumber(1)
              }}
            >
              {[10, 20, 50, 100].map((n) => (
                <option key={n} value={n}>
                  {n} 条 / 页
                </option>
              ))}
            </select>
            <button disabled={loading || current <= 1} onClick={() => setNumber(1)}>
              首页
            </button>
            <button disabled={loading || current <= 1} onClick={() => setNumber(current - 1)}>
              上一页
            </button>
            <button disabled={loading || !hasNext} onClick={() => setNumber(current + 1)}>
              下一页
            </button>
            <button disabled={loading || !pages || current >= pages} onClick={() => setNumber(pages)}>
              末页
            </button>
            <form
              key={current + '-' + pages}
              onSubmit={(e) => {
                e.preventDefault()
                setNumber(e.currentTarget.elements.jump.valueAsNumber)
              }}
            >
              前往{' '}
              <input
                aria-label="跳转页码"
                name="jump"
                type="number"
                required
                min="1"
                max={pages || 1}
                disabled={loading || !pages}
                defaultValue={pages ? current : ''}
              />{' '}
              页<button disabled={loading || !pages}>跳转</button>
            </form>
          </div>
        </div>
      </div>
      {modal && (
        <ResourceDialog
          request={request}
          tab={tab}
          modal={modal}
          close={() => setModal(null)}
          completed={completed}
          openEdit={() => setModal({ mode: 'edit', id: modal.id })}
          key={`${modal.mode}-${modal.id ?? 'new'}`}
        />
      )}
    </section>
  )
}

function FieldDisplay({ column, row }) {
  const value = row[column.key]
  if (column.kind === 'status') {
    return (
      <span className="status" data-state={String(value)}>
        <span aria-hidden="true" />
        {displayValue(column, value)}
      </span>
    )
  }
  if (column.kind === 'stock') {
    return (
      <span className={value === 0 ? 'empty-stock' : 'stock-number'}>
        {value} <small>件</small>
      </span>
    )
  }
  return <span className={column.kind || undefined}>{displayValue(column, value)}</span>
}

function TableMessage({ tab, loading, error, query, refresh }) {
  const Icon = loading ? RefreshCw : error ? CircleAlert : tab.icon
  return (
    <div className="table-message" role={error ? 'alert' : 'status'}>
      <span className="message-icon">
        <Icon size={25} className={loading ? 'spin' : ''} aria-hidden="true" />
      </span>
      <strong>
        {loading
          ? '正在读取数据'
          : error
            ? '暂时无法读取列表'
            : query
              ? '未找到匹配记录'
              : `暂无${tab.label}记录`}
      </strong>
      <p>
        {loading
          ? '请稍候。'
          : error || (query ? '请调整查询或筛选条件。' : `点击「新增${tab.label}」创建第一条记录。`)}
      </p>
      {error && (
        <button className="secondary" type="button" onClick={refresh}>
          重新加载
        </button>
      )}
    </div>
  )
}

function ResourceDialog({ request, tab, modal, close, completed, openEdit }) {
  const dialog = useRef(null)
  const { mode, id } = modal
  const reading = mode === 'view' || mode === 'edit'
  const [loading, setLoading] = useState(reading)
  const [row, setRow] = useState(null)
  const [values, setValues] = useState(() =>
    Object.fromEntries(tab.fields.map((field) => [field.key, fieldValue(field)])),
  )
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    const element = dialog.current
    element.showModal()
    return () => element.close()
  }, [])

  useEffect(() => {
    if (!reading) return
    const controller = new AbortController()
    request(`${tab.path}/${id}`, { signal: controller.signal })
      .then((record) => {
        setRow(record)
        setValues(Object.fromEntries(tab.fields.map((field) => [field.key, fieldValue(field, record)])))
      })
      .catch((failure) => {
        if (!controller.signal.aborted) setError(failure.message)
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false)
      })
    return () => controller.abort()
  }, [id, reading, tab])

  async function submit(event) {
    event.preventDefault()
    if (busy) return
    setBusy(true)
    setError('')
    try {
      if (mode === 'delete') {
        await request(`${tab.path}/${id}`, { method: 'DELETE' })
        completed(`已删除${tab.label} #${id}`, false)
      } else {
        const creating = mode === 'create'
        const updated = await request(creating ? tab.path : `${tab.path}/${id}`, {
          method: creating ? 'POST' : 'PUT',
          body: formPayload(tab, values, row),
        })
        completed(`已${creating ? '新增' : '更新'}${tab.label} #${updated[tab.id]}`, creating)
      }
    } catch (failure) {
      setError(failure.message)
    } finally {
      setBusy(false)
    }
  }

  const verbs = { create: '新增', edit: '编辑', view: '查看', delete: '删除' }
  const verb = verbs[mode]

  return (
    <dialog
      ref={dialog}
      className="dialog"
      aria-labelledby="dialog-title"
      onCancel={(event) => {
        event.preventDefault()
        if (!busy) close()
      }}
    >
      <div className="dialog-heading">
        <div>
          <h2 id="dialog-title">
            {verb}
            {tab.label}
          </h2>
          {id !== undefined && (
            <p>
              {tab.idLabel} · {id}
            </p>
          )}
        </div>
        <button type="button" className="icon-button" aria-label="关闭窗口" onClick={close} disabled={busy}>
          <X size={19} aria-hidden="true" />
        </button>
      </div>
      <form onSubmit={submit}>
        <div className="dialog-body">
          {error && (
            <div className="dialog-error" role="alert">
              <CircleAlert size={17} aria-hidden="true" />
              {error}
            </div>
          )}
          {loading && (
            <p role="status" className="muted">
              正在读取详情…
            </p>
          )}
          {mode === 'delete' && <p>确定删除这条{tab.label}记录吗？删除后无法通过此页面恢复。</p>}
          {mode === 'view' && row && (
            <dl className="details">
              {[...tab.columns, ...tab.details].map((column) => (
                <div key={column.key}>
                  <dt>{column.label}</dt>
                  <dd>
                    <FieldDisplay column={column} row={row} />
                  </dd>
                </div>
              ))}
            </dl>
          )}
          {(mode === 'create' || (mode === 'edit' && row)) && (
            <div className="fields">
              {tab.fields.map((field) => {
                const props = {
                  required: !field.optional,
                  value: values[field.key],
                  onChange: (event) => setValues({ ...values, [field.key]: event.target.value }),
                }
                return (
                  <label
                    key={field.key}
                    className={field.wide || field.type === 'textarea' ? 'field wide' : 'field'}
                  >
                    <span>
                      {field.label}
                      {field.optional && <small aria-hidden="true">选填</small>}
                    </span>
                    {field.type === 'select' ? (
                      <select {...props}>
                        {field.options.map(([key, label]) => (
                          <option key={key} value={key}>
                            {label}
                          </option>
                        ))}
                      </select>
                    ) : field.type === 'textarea' ? (
                      <textarea {...props} maxLength={field.maxLength} rows={3} />
                    ) : (
                      <input
                        {...props}
                        type={field.type}
                        min={field.min}
                        max={field.max}
                        step={field.step}
                        maxLength={field.maxLength}
                        placeholder={field.placeholder}
                        readOnly={mode === 'edit' && field.immutable}
                      />
                    )}
                  </label>
                )
              })}
              {tab.key === 'inventory' && (
                <p className="wide muted">
                  在库总量为可用库存与已预留数量之和。可用库存低于或等于补货点时提示补货。
                </p>
              )}
              {tab.key === 'orders' && (
                <p className="wide muted">按下单时的商品名称和单价填写。保存后按数量计算总额。</p>
              )}
            </div>
          )}
        </div>
        <div className="dialog-footer">
          <button type="button" className="secondary" onClick={close} disabled={busy}>
            {mode === 'view' ? (
              <>
                <ArrowLeft size={15} aria-hidden="true" />
                返回
              </>
            ) : (
              '取消'
            )}
          </button>
          {mode === 'view' ? (
            <button className="primary" type="button" onClick={openEdit} disabled={!row}>
              <Pencil size={15} aria-hidden="true" />
              编辑
            </button>
          ) : (
            <button
              type="submit"
              className={mode === 'delete' ? 'danger' : 'primary'}
              disabled={busy || loading || (mode === 'edit' && !row)}
            >
              {busy ? '正在处理…' : mode === 'delete' ? '确认删除' : '保存'}
            </button>
          )}
        </div>
      </form>
    </dialog>
  )
}
