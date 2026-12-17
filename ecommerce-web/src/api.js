export class ApiError extends Error {
  constructor(status, detail) {
    super(detail || `请求失败（HTTP ${status}）`)
    this.status = status
  }
}

export async function request(path, { method = 'GET', body, signal } = {}) {
  const response = await fetch(path, {
    method,
    headers: {
      Accept: 'application/json',
      ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
    signal,
  })

  if (response.status === 204) return
  const isJson = (response.headers.get('Content-Type') || '').includes('json')
  const data = isJson ? await response.json() : null
  if (!response.ok) throw new ApiError(response.status, data?.detail || data?.message)
  if (!isJson) throw new Error('服务返回了无法解析的响应')
  return data
}

export async function connect() {
  if (import.meta.env.DEV && new URLSearchParams(location.search).has('demo')) {
    return (await import('./demo')).demoRequest
  }
  return request
}
