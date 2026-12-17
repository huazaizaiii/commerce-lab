import test from 'node:test'
import assert from 'node:assert/strict'
import { interval,parse } from './metrics.mjs'

const base = 'process_start_time_seconds 10\njvm_threads_live_threads 8\n'
const example = base + `
jvm_memory_used_bytes{area="heap"} 1048576
jvm_memory_used_bytes{area="nonheap"} 1048576
http_server_requests_seconds_count{uri="/products/{id}",method="GET",status="200"} 8
http_server_requests_seconds_count{uri="/products/{id}",method="GET",status="404"} 1
http_server_requests_seconds_count{uri="/products/{id}",method="GET",status="500"} 1
http_server_requests_seconds_sum{uri="/products/{id}",method="GET",status="200"} 0.02
http_server_requests_seconds_bucket{uri="/products/{id}",method="GET",le="0.005"} 7
http_server_requests_seconds_count{uri="/actuator/prometheus",method="GET",status="200"} 90`
test('Route aggregation excludes management traffic',()=>{
  const current=parse(example)
  assert.equal(current.heap,1)
  assert.deepEqual(interval(current,parse(base)).changes,{
    'GET /products/{id}':{ count:10,client:1,errors:1,ms:20,buckets:{5:7} }
  })
})
test('No duplicate requests after idle time, cold start, restart or recovery',()=>{
  const current=parse(example)
  for(const old of [current,undefined,null,{boot:4}])assert.deepEqual(interval(current,old).changes,{})
  assert.throws(()=>parse('up 0'))
})

test('Stage timing, pending work and I/O failures survive independent scrape boundaries',()=>{
  const key='GET /products/page'
  const tags='method="GET",stage="acquire",uri="/products/page"'
  const pending=parse(base+'commerce_stage_active{'+tags+'} 3')
  const next=parse(base+`
commerce_stage_active{${tags}} 1
commerce_stage_seconds_count{${tags},outcome="ok"} 1
commerce_stage_seconds_count{${tags},outcome="timeout"} 1
commerce_stage_seconds_sum{${tags},outcome="timeout"} 30
commerce_stage_seconds_sum{${tags},outcome="ok"} 0.05
http_server_requests_seconds_count{method="GET",uri="/products/page",status="200",error="IOException"} 1
tomcat_threads_busy_threads{name="http-nio-0.0.0.0-8081"} 42
tomcat_threads_busy_threads{name="http-nio-0.0.0.0-9081"} 1`)
  assert.equal(interval(pending,null).phases[key].acquire.active,3)
  const tick=interval(next,pending)
  assert.deepEqual(tick.phases[key].acquire,{active:1,count:2,ms:30050,timeout:1,fail:0})
  assert.equal(tick.busy,42)
  assert.equal(tick.changes[key].io,1)
  for(const old of [next,null,{boot:9}])assert.equal(interval(next,old).phases[key].acquire.timeout,0)
})
