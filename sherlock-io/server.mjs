import { collect } from './database.mjs'
import { DatabaseSync } from 'node:sqlite'
import { createServer } from 'node:http'
import { readFileSync } from 'node:fs'
import { parse, interval } from './metrics.mjs'

const services = { catalog:9081, order:9082, inventory:9083 }
const docker = process.env.DOCKER_TARGETS === 'true'
const db = new DatabaseSync(process.env.STORAGE || 'metrics.db')
db.exec('PRAGMA journal_mode=WAL; CREATE TABLE IF NOT EXISTS ticks(t INTEGER PRIMARY KEY, body TEXT NOT NULL)')
const save = db.prepare('INSERT INTO ticks VALUES(?,?)')
const prune = db.prepare('DELETE FROM ticks WHERE t < ?')
const history = db.prepare('SELECT t,body FROM ticks WHERE t >= ? ORDER BY t')
const last = {}
async function scrape(name, port) {
  const host = docker ? name + '-service' : '127.0.0.1'
  try {
    const response = await fetch('http://' + host + ':' + port + '/actuator/prometheus', {
      signal: AbortSignal.timeout(3000), redirect:'error', headers:{ Accept:'text/plain' }
    })
    if (!response.ok) throw new Error('HTTP ' + response.status)
    const now = parse(await response.text())
    const sample = interval(now, last[name])
    last[name] = now
    return [name,sample]
  } catch (error) {
    if (last[name] !== null) console.warn(name,error.message)
    last[name] = null
    return [name,{ up:false }]
  }
}
async function tick() {
  const t = Date.now()
  const samples = await Promise.all([...Object.entries(services).map(([name,port]) => scrape(name,port)), collect('redis'), collect('mysql')])
  save.run(t, JSON.stringify(Object.fromEntries(samples)))
  prune.run(t - 86400000)
  setTimeout(tick,Math.max(100,5000 - (Date.now()-t)))
}
const files = new Map([['/','index.html'],['/app.js','app.js'],['/style.css','style.css']])
createServer((req,res) => {
  const { pathname,searchParams } = new URL(req.url,'http://localhost')
  res.setHeader('Cache-Control','no-store')
  if (pathname === '/api/history') {
    const minutes = Number(searchParams.get('minutes'))
    if (![5,15,60,360,1440].includes(minutes)) return res.writeHead(400).end()
    const since = Date.now() - minutes*60000
    res.setHeader('Content-Type','application/json')
    res.end(JSON.stringify(history.all(since).map(({t,body}) => ({t,...JSON.parse(body)}))))
  } else if (files.has(pathname)) {
    res.setHeader('Content-Type',pathname==='/'?'text/html; charset=utf-8':pathname.endsWith('css')?'text/css':'text/javascript')
    res.end(readFileSync(new URL('./public/'+files.get(pathname),import.meta.url)))
  } else res.writeHead(404).end()
}).listen(9090,docker?'0.0.0.0':'127.0.0.1')
tick()
