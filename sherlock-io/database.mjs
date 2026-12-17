import Redis from 'ioredis'
import mysql from 'mysql2'

const env = process.env
const host = name => env.DOCKER_TARGETS === 'true' ? name : '127.0.0.1'
let redis, sql

async function readRedis() {
  if (!redis) {
    redis = new Redis({
      host: env.REDIS_HOST || host('redis'), port: Number(env.REDIS_PORT || 6379),
      username: env.REDIS_USER || undefined, password: env.REDIS_PASSWORD || undefined,
      lazyConnect: true, retryStrategy: () => null, enableReadyCheck: false
    })
    redis.on('error', () => {}) // connect and info reject on failure
    await redis.connect()
  }
  const info = await redis.info()
  return Object.fromEntries(Array.from(info.matchAll(/^(\w+):(\d+)\r?$/gm), ([,k,v]) => [k,Number(v)]))
}

async function readMysql() {
  if (!sql) {
    sql = mysql.createConnection({
      host: env.MYSQL_HOST || host('inventory-mysql'), port: Number(env.MYSQL_PORT || 3306),
      user: env.MYSQL_USER || 'inventory', password: env.MYSQL_PASSWORD ?? 'inventory-local'
    })
    sql.on('error', () => { sql = null })
  }
  const [rows] = await sql.promise().query(`SHOW GLOBAL STATUS WHERE Variable_name IN
    ('Uptime','Threads_connected','Threads_running','Queries','Slow_queries',
     'Innodb_buffer_pool_reads','Innodb_buffer_pool_read_requests','Innodb_row_lock_current_waits')`)
  return Object.fromEntries(rows.map(row => [row.Variable_name,Number(row.Value)]))
}

export function databaseSample(name, now, old) {
  const redisMode = name === 'redis'
  const uptime = redisMode ? 'uptime_in_seconds' : 'Uptime'
  if (!Number.isFinite(now[uptime])) throw Error('Missing uptime')
  const dt = (now.t - old?.t)/1000
  const ready = dt > 0 && dt < 9 && now[uptime] >= old[uptime]
  const delta = key => ready && now[key] >= old[key] ? now[key]-old[key] : null
  const rate = key => delta(key) == null ? null : delta(key)/dt
  if (redisMode) {
    const hits = delta('keyspace_hits'), misses = delta('keyspace_misses')
    return {
      up:true, clients:now.connected_clients, blocked:now.blocked_clients,
      memory:now.used_memory/1048576, rss:now.used_memory_rss/1048576,
      ops:rate('total_commands_processed'), evicted:rate('evicted_keys'), expired:rate('expired_keys'),
      hit:hits != null && misses != null && hits+misses ? 100*hits/(hits+misses) : null
    }
  }
  const reads = delta('Innodb_buffer_pool_reads'), requests = delta('Innodb_buffer_pool_read_requests')
  return {
    up:true, connections:now.Threads_connected, running:now.Threads_running,
    qps:rate('Queries'), slow:rate('Slow_queries'), waits:now.Innodb_row_lock_current_waits,
    hit:requests && reads != null ? 100*(1-reads/requests) : null
  }
}

const last = {}
export async function collect(name) {
  let timer
  try {
    const values = await Promise.race([
      name === 'redis' ? readRedis() : readMysql(),
      new Promise((_,reject) => { timer = setTimeout(() => reject(Error('Timeout')),3000) })
    ])
    const now = {...values,t:Date.now()}
    const sample = databaseSample(name,now,last[name])
    last[name] = now
    return [name,sample]
  } catch (error) {
    if (last[name] !== null) console.warn(name,error.code || '采集失败')
    last[name] = null
    if (name === 'redis') { redis?.disconnect(); redis = null }
    else { sql?.destroy(); sql = null }
    return [name,{up:false}]
  } finally {
    clearTimeout(timer)
  }
}
