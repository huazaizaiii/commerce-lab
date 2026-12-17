const el = id => document.getElementById(id)
const names = {catalog:'商品',order:'订单',inventory:'库存'}
const colors = ['#216ae5','#009984','#9255db']
const all = Object.keys(names)
const time = t => new Date(t).toLocaleTimeString('zh-CN',{hour12:false})
const fmt = (v,d=1) => v==null?'—':Number(v.toFixed(d)).toLocaleString('zh-CN')
const empty = () => ({count:0,errors:0,client:0,ms:0,buckets:{}})
function add(a,b){
  for(const k of ['count','errors','client','ms']) a[k]+=b[k]
  for(const [k,n] of Object.entries(b.buckets)) a.buckets[k]=(a.buckets[k]||0)+n
}
function pct(a,p){
  if (!a.count) return '—'
  for (const [ms,n] of Object.entries(a.buckets)) if(n>=p*a.count) return '≤ '+ms+' ms'
  return '> 30 s'
}
let data=[], paused=false, request, plots=[]
function plot(parent,title,series,unit=''){
  const card=document.createElement('article')
  card.innerHTML='<h2>'+title+'</h2><div class="key"></div><canvas></canvas>'
  el(parent).append(card)
  const legend=card.querySelector('.key'), canvas=card.querySelector('canvas')
  const draw=(focus=-1)=>{
    const w=canvas.clientWidth,h=canvas.clientHeight,scale=devicePixelRatio
    canvas.width=w*scale; canvas.height=h*scale
    const c=canvas.getContext('2d')
    c.scale(scale,scale)
    const x=i=>46+(w-59)*i/Math.max(1,data.length-1)
    const max=Math.max(0.01,...series.map(s=>Math.max(...s.values.map(v=>v??0))))*1.15
    const y=v=>h-25-(h-38)*v/max
    c.font='11px system-ui'
    for(let i=0;i<=4;i++){
      const value=max*i/4, height=y(value)
      c.fillStyle='#718297';c.fillText(fmt(value,max<1?3:1),1,height+4)
      c.fillStyle='#e6ecf3';c.fillRect(44,height,w-54,1)
    }
    c.fillStyle='#718297'
    c.fillText(time(data[0].t),42,h-3)
    c.fillText(time(data.at(-1).t),w-53,h-3)
    legend.replaceChildren()
    for(const {label,color,values} of series){
      const item=document.createElement('span')
      const val=values.at(focus)
      item.innerHTML='<i style="background:'+color+'"></i>'+label+' '+fmt(val,2)+(val==null?'':unit)
      legend.append(item)
      c.strokeStyle=c.fillStyle=color;c.lineWidth=2;c.beginPath()
      let pen=false
      values.forEach((v,i)=>{
        if(v==null){pen=false;return}
        if(!pen || data[i].t-data[i-1].t>9000)c.moveTo(x(i),y(v))
        else c.lineTo(x(i),y(v))
        if(i===focus||values[i+1]==null||values[i-1]==null)c.fillRect(x(i)-2,y(v)-2,4,4)
        pen=true
      })
      c.stroke()
    }
    if(focus>=0){
      c.fillStyle='#687e9a88';c.fillRect(x(focus),8,1,h-30)
      legend.append(time(data[focus].t))
    }
  }
  canvas.onpointermove=e=>draw(Math.round(Math.max(0,Math.min(1,(e.offsetX-46)/(canvas.clientWidth-59)))*(data.length-1)))
  canvas.onpointerleave=()=>draw()
  plots.push(draw);draw()
}
const views={
  api:{title:'API 性能监控'},
  redis:{
    title:'Redis 监控',
    cards:[['命令速率','ops','次 / 秒'],['键命中率','hit','%'],['已用内存','memory','MiB'],['客户端连接','clients','个']],
    charts:[
      ['命令速率 · 次/s',{ops:'命令'}],
      ['键命中率 · %',{hit:'命中率'}],
      ['内存 · MiB',{memory:'已用',rss:'常驻内存'}],
      ['客户端连接',{clients:'已连接',blocked:'阻塞'}],
      ['键过期与淘汰 · 个/s',{expired:'过期',evicted:'淘汰'}]
    ]
  },
  mysql:{
    title:'MySQL 监控',
    cards:[['查询速率','qps','QPS'],['慢查询','slow','次 / 秒'],['当前连接','connections','个'],['缓冲池命中率','hit','%']],
    charts:[
      ['查询速率 · QPS',{qps:'查询'}],
      ['慢查询 · 次/s',{slow:'慢查询'}],
      ['连接与线程',{connections:'已连接',running:'运行中'}],
      ['InnoDB 缓冲池命中率 · %',{hit:'命中率'}],
      ['InnoDB 行锁等待',{waits:'当前等待数'}]
    ]
  }
}
function showStats(stats){
  el('stats').innerHTML=stats.map(([label,value,info])=>'<article>'+label+'<strong>'+value+'</strong><small>'+info+'</small></article>').join('')
}
function renderDatabase(tab,latest){
  const {title,cards,charts}=views[tab]
  const sample=latest[tab]
  const status=sample?.up?'在线':sample?'采集失败':'等待采样'
  el('live').textContent=(paused?'已暂停':status)+' · '+time(latest.t)
  el('notice').textContent=sample?.up?'':title+' · '+status+(sample?'，请检查网络和采集账号。':'')
  showStats(cards.map(([label,key,unit])=>[label,fmt(sample?.[key],2),unit]))
  for(const [heading,fields] of charts){
    plot('traffic',heading,Object.entries(fields).map(([key,label],i)=>({
      label,color:colors[i],values:data.map(d=>d[tab]?.[key])
    })))
  }
}
const stageLabels={delay:'人工延迟',acquire:'获取数据库连接',count:'COUNT 计数',page:'分页取数',sql:'其他 SQL',app:'应用处理',write:'响应写出'}
function diagnose(selected,filter){
  const stages=Object.keys(stageLabels)
  const series=data.map(tick=>{
    const group=Object.fromEntries(stages.map(k=>[k,{count:0,ms:0,active:0,timeout:0,fail:0}]))
    let io=0
    for(const n of selected){
      for(const [route,metrics] of Object.entries(tick[n].phases||{})){
        if(filter&&route!==filter)continue
        for(const [stage,point] of Object.entries(metrics)){
          for(const field of Object.keys(group[stage]))group[stage][field]+=point[field]
        }
      }
      for(const [route,delta] of Object.entries(tick[n].changes||{})){
        if(!filter||route===filter)io+=delta.io||0
      }
    }
    return {group,io,live:selected.some(n=>tick[n].up&&tick[n].phases)}
  })
  const last=series.at(-1)
  const rows=stages.map(stage=>{
    const row={stage,count:0,ms:0,peak:0,timeout:0,fail:0}
    for(const s of series){
      const v=s.group[stage]
      for(const k of ['count','ms','timeout','fail'])row[k]+=v[k]
      row.peak=Math.max(row.peak,v.active)
    }
    row.avg=row.count?row.ms/row.count:null
    return row
  })
  const max=Math.max(0.001,...rows.map(r=>r.avg||0))
  const alerts=[]
  if(last.group.acquire.active)alerts.push('当前有 '+last.group.acquire.active+' 次连接获取尚未完成')
  for(const r of rows){
    if(r.timeout)alerts.push(stageLabels[r.stage]+'超时 '+r.timeout+' 次')
    if(r.fail)alerts.push(stageLabels[r.stage]+'异常 '+r.fail+' 次')
  }
  const io=series.reduce((sum,s)=>sum+s.io,0)
  if(io)alerts.push('HTTP I/O 异常 '+io+' 次（含可能的客户端断开）')
  const top=rows.filter(r=>r.count).sort((a,b)=>b.ms-a.ms)[0]
  el('diagnosis').className=alerts.length?'warn':''
  el('diagnosis').textContent=alerts.join(' · ')||(top?'窗口内累计耗时最多的是'+stageLabels[top.stage]+'，单次平均 '+fmt(top.avg,2)+' ms。未记录到阶段超时。':'暂无已完成的阶段样本，请查看当前执行数和服务采集状态。')
  const body=el('stages')
  body.replaceChildren()
  for(const r of rows){
    const tr=body.insertRow()
    tr.insertCell().textContent=stageLabels[r.stage]
    const bar=tr.insertCell()
    bar.innerHTML='<div class="track"><div style="width:'+100*(r.avg||0)/max+'%"></div></div>'
    for(const value of [fmt(r.avg,2),fmt(r.count),last.live?last.group[r.stage].active:'—',r.peak,r.timeout,r.fail]){
      tr.insertCell().textContent=value
    }
  }
  el('phasePlots').replaceChildren()
  const chart=(title,keys,fn)=>plot('phasePlots',title,keys.map((key,i)=>({
    label:stageLabels[key],color:colors[i],values:series.map(s=>s.live?fn(s.group[key]):null)
  })))
  chart('单次平均耗时 · ms',['acquire','count','page'],p=>p.count?p.ms/p.count:null)
  chart('正在执行 · 次',['acquire','count','page'],p=>p.active)
}

function render(){
  const hash=location.hash.slice(1)
  const tab=Object.hasOwn(views,hash)?hash:'api'
  for(const link of document.querySelectorAll('nav a')){
    link.setAttribute('aria-current',link.hash==='#'+tab?'page':'false')
  }
  document.querySelector('h1').textContent=views[tab].title
  document.title='Sherlock IO · '+views[tab].title
  for(const id of ['service','route','apiDetails'])el(id).hidden=tab!=='api'
  el('dbFooter').hidden=tab==='api'
  plots=[]
  for(const id of ['runtime','traffic','rows','services','stats'])el(id).replaceChildren()

  if(!data.length){el('notice').textContent='等待首个采样点…';return}
  const latest=data.at(-1)
  if(tab!=='api')return renderDatabase(tab,latest)
  const selected=el('service').value?[el('service').value]:all
  const routes=new Map(), total=empty()
  const filter=el('route').value
  const samples=data.map((tick,i)=>{
    const a=empty()
    for(const n of selected){
      for(const [key,value] of Object.entries(tick[n].changes||{})){
        if(!routes.has(key))routes.set(key,empty())
        add(routes.get(key),value)
        if(!filter||key===filter){add(a,value);add(total,value)}
      }
    }
    const dt=i?(tick.t-data[i-1].t)/1000:5
    return selected.every(n=>tick[n].ready)&&dt<9?{...a,qps:a.count/dt}:null
  })
  const phaseKeys=data.flatMap(t=>selected.flatMap(n=>Object.keys(t[n].phases||{})))
  const options=[...new Set([...routes.keys(),...phaseKeys,...(filter?[filter]:[])])].sort()
  el('route').replaceChildren(new Option('全部接口',''),...options.map(k=>new Option(k,k)))
  el('route').value=filter
  const down=selected.filter(n=>!latest[n].up)
  el('notice').textContent=down.length?down.map(n=>names[n]).join('、')+'服务采集失败，汇总数据可能不完整。':''
  el('live').textContent=(paused?'已暂停':'●  '+all.filter(n=>latest[n].up).length+'/3 在线')+' · '+time(latest.t)
  const stats=[
    ['请求总量',fmt(total.count),'当前窗口累计'],
    ['实时吞吐量',fmt(samples.at(-1)?.qps,2),'QPS · 最近采样间隔'],
    ['P95 延迟',pct(total,.95),'P99  '+pct(total,.99)],
    ['服务端错误率',total.count?fmt(100*total.errors/total.count,2)+'%':'—','5xx  '+total.errors+'　4xx  '+total.client]
  ]
  showStats(stats)
  diagnose(selected,filter)
  const line=(label,color,fn)=>({label,color,values:samples.map(a=>a?fn(a):null)})
  plot('traffic','请求速率 · QPS',[line('请求',colors[0],a=>a.qps),line('5xx','#d94757',a=>a.qps*(a.errors/(a.count||1)))])
  plot('traffic','平均响应时间 · ms',[line('平均延迟',colors[1],a=>a.count?a.ms/a.count:null)])
  for(const [key,a] of [...routes].sort((a,b)=>b[1].count-a[1].count)){
    if(filter&&key!==filter)continue
    const tr=el('rows').insertRow()
    const button=document.createElement('button')
    button.textContent=key;button.onclick=()=>{el('route').value=key;render()}
    tr.insertCell().append(button)
    for(const value of [a.count,fmt(a.ms/a.count,2)+' ms',pct(a,.95),pct(a,.99),a.client,a.errors])tr.insertCell().textContent=value
  }
  if(!el('rows').children.length)el('rows').innerHTML='<tr><td colspan="7">当前窗口没有匹配的业务请求</td></tr>'
  for(const n of selected){
    const s=latest[n]
    const card=document.createElement('article')
    const items=[['进程 CPU',fmt(s.cpu,2)+'%'],['堆内存',fmt(s.heap)+' MiB'],['存活线程',s.threads],['数据库连接 · 活跃 / 上限',s.connections+' / '+s.max],['等待连接',s.pending],['Tomcat 忙碌 / 上限',fmt(s.busy)+' / '+fmt(s.threadMax)]]
    card.innerHTML='<div class="name"><i style="background:'+colors[all.indexOf(n)]+'"></i>'+names[n]+'服务<span style="color:'+(s.up?'#008469':'#cf3c51')+'">'+(s.up?'在线':'采集失败')+'</span></div>'+
      (s.up?'<div class="metrics">'+items.map(([k,v])=>'<div><small>'+k+'</small><b>'+v+'</b></div>').join('')+'</div>':'')
    el('services').append(card)
  }
  for(const [title,key] of [['进程 CPU · %','cpu'],['JVM 堆内存 · MiB','heap'],['存活线程数','threads'],['数据库活跃连接数','connections'],['等待数据库连接的线程','pending'],['Tomcat 忙碌线程','busy']]){
    plot('runtime',title,selected.map(n=>({label:names[n],color:colors[all.indexOf(n)],values:data.map(d=>d[n][key])})))
  }
}
async function refresh(){
  request?.abort()
  request=new AbortController()
  try{
    const response=await fetch('/api/history?minutes='+el('range').value,{signal:request.signal})
    if(!response.ok)throw Error()
    data=await response.json()
    render()
  }catch(error){
    if(error.name!=='AbortError'){el('notice').textContent='无法读取采集数据，请检查监控服务。';el('live').textContent='连接中断';console.error(error)}
  }
}
el('pause').onclick=()=>{
  paused=!paused
  el('pause').textContent=paused?'继续刷新':'暂停刷新'
  if(paused){request?.abort();render()}else refresh()
}
el('range').onchange=refresh
el('service').onchange=()=>{el('route').value='';render()}
el('route').onchange=render
window.onhashchange=render
render()
window.onresize=()=>plots.forEach(draw=>draw())
refresh()
setInterval(()=>{if(!paused&&!document.hidden)refresh()},5000)
