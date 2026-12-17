import test from 'node:test'
import assert from 'node:assert/strict'
import { databaseSample } from './database.mjs'

test('Redis rates, memory and hit ratio use the latest interval',()=>{
  const old={t:0,uptime_in_seconds:100,total_commands_processed:800,keyspace_hits:20,keyspace_misses:40}
  const now={...old,t:4000,used_memory:2097152,total_commands_processed:820,keyspace_hits:23,keyspace_misses:41}
  const s=databaseSample('redis',now,old)
  assert.equal(s.ops,5)
  assert.equal(s.memory,2)
  assert.equal(s.hit,75)
  assert.equal(databaseSample('redis',now).ops,null)
  assert.equal(databaseSample('redis',{...now,t:12000},old).ops,null)
  assert.equal(databaseSample('redis',{...now,keyspace_hits:0},old).hit,null)
})

test('MySQL rates and buffer pool ratio handle idle periods and restart',()=>{
  const old={t:0,Uptime:100,Queries:500,Slow_queries:10,Innodb_buffer_pool_reads:10,Innodb_buffer_pool_read_requests:100}
  const now={...old,t:5000,Queries:550,Slow_queries:11,Innodb_buffer_pool_reads:11,Innodb_buffer_pool_read_requests:120}
  const s=databaseSample('mysql',now,old)
  assert.equal(s.qps,10)
  assert.equal(s.slow,0.2)
  assert.equal(s.hit,95)
  assert.equal(databaseSample('mysql',{...old,t:5000},old).hit,null)
  assert.equal(databaseSample('mysql',{...now,Uptime:1},old).qps,null)
  assert.equal(databaseSample('mysql',{...now,Queries:0},old).qps,null)
})
