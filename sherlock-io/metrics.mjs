// Only accept the fixed business route families. Micrometer supplies URI templates.
export function parse(text) {
  const data = { heap: 0, routes: {}, stages: {} }
  for (const line of text.split('\n')) {
    if (!line || line.startsWith('#')) continue
    const match = line.match(/^(\w+)(?:\{(.*)\})?\s+(\S+)/)
    if (!match) continue
    const [, metric, labels = '', raw] = match
    const value = Number(raw)
    if (!Number.isFinite(value)) continue
    switch (metric) {
      case 'process_start_time_seconds': data.boot = value; break
      case 'process_cpu_usage': data.cpu = value >= 0 ? value * 100 : null; break
      case 'jvm_memory_used_bytes':
        if (labels.includes('area="heap"')) data.heap += value / 1048576
        break
      case 'jvm_threads_live_threads': data.threads = value; break
      case 'hikaricp_connections_active': data.connections = value; break
      case 'hikaricp_connections_pending': data.pending = value; break
      case 'hikaricp_connections_max': data.max = value; break
      case 'tomcat_threads_busy_threads':
      case 'tomcat_threads_config_max_threads':
        if (/name="[^"]*-808[123]"/.test(labels)) data[metric.includes('busy')?'busy':'threadMax'] = value
        break
      case 'commerce_stage_active':
      case 'commerce_stage_seconds_count':
      case 'commerce_stage_seconds_sum':
      case 'http_server_requests_seconds_count':
      case 'http_server_requests_seconds_sum':
      case 'http_server_requests_seconds_bucket': {
        const { method, uri, status, le, stage, outcome, error, exception } = Object.fromEntries(
          Array.from(labels.matchAll(/(\w+)="([^"]*)"/g), m => [m[1],m[2]]))
        if (!/^\/(?:lab\/)?(?:products|inventory|orders)(?:\/|$)/.test(uri)) break
        const key = method + ' ' + uri
        if (metric.startsWith('commerce_stage_')) {
          if (!['app','delay','acquire','count','page','sql','write'].includes(stage)) break
          const stages = data.stages[key] ??= {}
          const point = stages[stage] ??= {active:0,count:0,ms:0,fail:0,timeout:0}
          if (metric.endsWith('_active')) point.active = value
          else if (metric.endsWith('_sum')) point.ms += value * 1000
          else {
            point.count += value
            if (outcome === 'timeout') point.timeout += value
            if (outcome === 'error') point.fail += value
          }
          break
        }
        const route = data.routes[key] ??= { count:0, ms:0, client:0, errors:0, buckets:{} }
        if (metric.endsWith('_count')) {
          route.count += value
          if (/IOException|ClientAbortException|AsyncRequestNotUsableException/.test(error || exception))
            route.io = (route.io || 0) + value
          if (status?.startsWith('4')) route.client += value
          if (status?.startsWith('5')) route.errors += value
        } else if (metric.endsWith('_sum')) route.ms += value * 1000
        else if (Number.isFinite(+le)) {
          const bound = Math.round(+le * 1000)
          route.buckets[bound] = (route.buckets[bound] || 0) + value
        }
      }
    }
  }
  if (!data.boot || !data.threads) throw new Error('Missing JVM metrics')
  return data
}

// A new route within an observed JVM starts at zero. Never replay historical
// counts on startup, after a failed scrape or across a process restart.
export function interval(current, previous) {
  const { routes, stages, boot, ...gauges } = current
  const ready = previous?.boot === boot
  const changes = {}
  if (ready) for (const [key, r] of Object.entries(routes)) {
    const old = previous.routes[key]
    const count = r.count - (old?.count || 0)
    if (count <= 0) continue
    const delta = { count, buckets:{} }
    for (const k of ['ms','client','errors']) delta[k] = Math.max(0, r[k] - (old?.[k] || 0))
    for (const [bound,n] of Object.entries(r.buckets)) delta.buckets[bound] = n - (old?.buckets[bound] || 0)
    if (r.io) delta.io = Math.max(0, r.io - (old?.io || 0))
    changes[key] = delta
  }
  const phases = {}
  for (const [key, group] of Object.entries(stages)) {
    for (const [name, point] of Object.entries(group)) {
      const old = previous?.stages?.[key]?.[name]
      const delta = {active:point.active}
      for (const field of ['count','ms','timeout','fail'])
        delta[field] = ready ? Math.max(0, point[field] - (old?.[field] || 0)) : 0
      if (delta.count || delta.active) (phases[key] ??= {})[name] = delta
    }
  }
  return { ...gauges, ready, changes, phases, up:true }
}
