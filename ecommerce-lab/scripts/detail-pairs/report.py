"""Summarise completed LoadLab runs. All percentages use the unrounded original counts."""
from pathlib import Path
import csv,json,statistics as stats,collections,sys
ROOT=Path(__file__).resolve().parents[2]
services={'catalog':('商品','products','id'),'order':('订单','orders','id'),'inventory':('库存','inventory','productId')}
steps=['D0','D3','D4','D5','D6','D7','D8','D9']
names=['直接查询 MySQL','Redis Cache Aside','空值缓存','布隆过滤器','同键回源互斥','随机过期时间','回源并发保护','进程内 L1 缓存']
grid=[1,8,16,32,64,128,256,512]
def folder(s):return ROOT/(s+'-service')/'performance-test'
def getrow(p):
    data=json.loads(p.read_text());r=data['loadlab'];c=r['Config'];label=data['label']
    a,b=data['before'],data['after']
    delta=lambda key:b.get(key,0)-a.get(key,0)
    avg=lambda name:round(1000*delta(name+'_sum')/delta(name+'_count'),4) if delta(name+'_count') else 0
    assert r['State']=='done' and r['Active']==0 and r['Count']==sum(r['Codes'].values())==sum(q['Count'] for q in r['Series'])
    assert a['hikaricp_connections_max']==b['hikaricp_connections_max']==(16 if 'inventory-service' in p.parts else 10)
    assert r['P50']<=r['P95']<=r['P99']
    code='404' if label.startswith(('unique','repeat')) else '200'
    ok=r['Codes'].get(code,0);n=r['Count'];sec=r['Elapsed']
    return dict(stage=p.parent.name,label=label,workers=c['Workers'],seconds=sec,count=n,expected=code,ok=ok,
        qps=ok/sec,rate=ok/n,errors=n-ok,p50=r['P50'],p95=r['P95'],p99=r['P99'],sql=int(delta('sql_count')),
        sql10000=10000*delta('sql_count')/n,db_ms=avg('sql'),wait_ms=avg('acquire'),server_ms=avg('http'),
        filtered=int(delta('pairs_filtered_total')),local=int(delta('pairs_local_total')),codes=str(r['Codes']),
        target=c['Target'],start=c['Start'])
def read(s):
    base=folder(s)/'pairs'
    stages={}
    for v in steps:
        d=base/v
        if not (d/'passed.txt').exists():break
        assert json.loads((d/'passed.txt').read_text())['responses']==json.loads((base/'D0/passed.txt').read_text())['responses']
        rows=[getrow(p) for p in d.glob('*.json')]
        stages[v]={r['label']:r for r in rows}
        assert all(r['target'].startswith('http://127.0.0.1:18381/'+services[s][1]+'/') for r in rows)
    return stages
def ladder(d):return [d['hot'+str(n)] for n in grid]
def top(rows):return max(rows,key=lambda r:r['qps'])
def rounds(d):
    lead=top([r for r in ladder(d) if r['rate']>=.999])
    tri=[lead,d['confirm1'],d['confirm2']]
    assert len({r['workers'] for r in tri})==1
    return tri
def median(d):return sorted(rounds(d),key=lambda r:r['qps'])[1]
def peak(d):return top(ladder(d)+rounds(d)[1:])
def images(mods):
    for s in mods:
        for arm in ('single','standby'):
            p=folder(s)/'failover'/(arm+'.json')
            if p.exists():yield folder(s),'HA-'+arm,p
        for v,d in read(s).items():
            keys=[('peak',peak(d)['label'])]
            for key in ('repeat32','unique32','burst3','expiry','down'):
                if key in d:keys.append((key,key))
            for tag,k in keys:yield folder(s),v+'-'+tag,folder(s)/'pairs'/v/(k+'.json')
def tab(head,rows):
    cols=head.split()
    lines=['|'+'|'.join(cols)+'|','|'+'---|'*len(cols)]
    for row in rows:
        assert len(row)==len(cols),(row,cols)
        lines.append('|'+'|'.join(map(str,row))+'|')
    return '\n'.join(lines)+'\n'
def q(x):return f'{x:,.1f}'
def pct(a,b):return f'{(b/a-1)*100:+.3f}%' if a else '—'
def link(r):return f"[{r['stage']} · {r['label']}](pairs/{r['stage']}/{r['label']}.json)"
def fields(r):
    return [link(r),r['workers'],q(r['qps']),f"{r['rate']*100:.3f}%",r['p50'],r['p95'],r['p99'],r['sql'],r['codes']]
head='样本 并发 有效QPS 符合预期 P50 P95 P99 SQL 状态分布'
def table(rows):return tab(head,[fields(r) for r in rows])
def impact(a,b):
    return f"有效 QPS 从 **{q(a['qps'])} 到 {q(b['qps'])}**（{pct(a['qps'],b['qps'])}），P95 从 {a['p95']} 到 {b['p95']} ms，符合预期的比例从 {100*a['rate']:.3f}% 到 {100*b['rate']:.3f}%。"
def title(i):return f'{steps[i-1]} → {steps[i]} · {names[i]}'
def filename(i):return steps[i-1]+'-vs-'+steps[i]+'.md'
def pics(a,b,tag):
    return '\n## LoadLab 实测回放\n\n从下列版本的原始 JSON 生成。界面按 2xx 算成功，故预期 404 的专项会显示红色。\n\n'+'\n\n'.join(f'![{v} {tag}](screenshots/{v}-{tag}.png)' for v in [a,b])+'\n'
def compare(s,i,d):
    u,v=steps[i-1:i+1];left,right=d[u],d[v]
    both=[left,right]
    a,b=map(peak,both);ma,mb=map(median,both)
    intro=f"""# {services[s][0]}详情 · {title(i)}

[服务报告](README.md) · [逐档数据](tables.md) · [复现与口径](../../scripts/detail-pairs/README.md)

对照组为 {u}，实验组为 {v}。每一对只改变标题中的策略。延迟单位 ms，点击样本可查看请求配置、每秒结果和服务端指标。

"""
    tag='peak'
    hotspot=f"""## 热点集最高吞吐

单轮最大值包含失败轮，只计 200 的吞吐。{impact(a,b)}

{table([a,b])}
各自复测档三轮中位数如下。{impact(ma,mb)}

{table([ma,mb])}
固定 64 并发时，{impact(left['hot64'],right['hot64'])}

{table([left['hot64'],right['hot64']])}
"""
    if i in (1,7):
        summary=f"单轮最大成功 QPS {q(a['qps'])} → {q(b['qps'])}（{pct(a['qps'],b['qps'])}）"
        if i==1:
            body='Redis 使用固定 120 秒 TTL。热点集 1,000 个 ID，预热后比较。观察同并发的 SQL 和连接等待，避免只比较不同并发的延迟。Redis 未命中会增加一次读取和回填。\n\n'+hotspot
            body+=tab('样本 每万请求SQL 平均连接获取ms 平均JDBC执行ms',[[link(r),q(r['sql10000']),r['wait_ms'],r['db_ms']] for r in (left['hot64'],right['hot64'])])
        else:
            hit=mb['local']/mb['count']
            body=f'每个进程最多保留 4,096 个结果，有效期 2 秒。复测中位轮的 L1 命中占请求数 {hit:.2%}。热点集可以完全装入本地缓存，写多或跨实例时需另做失效与一致性测试。\n\n'+hotspot
            body+='## Redis 离线时的可用性\n\n'+impact(left['down'],right['down'])+'\n\n'+table([left['down'],right['down']])
    elif i in (2,3):
        key='repeat' if i==2 else 'unique';tag=key+'32'
        x,y=left[tag],right[tag]
        summary=f"32 并发每万请求 SQL {q(x['sql10000'])} → {q(y['sql10000'])}（{pct(x['sql10000'],y['sql10000'])}）"
        body='## 穿透专项\n\n'
        if i==2:
            body+='同一档重复读取同一个不存在的 ID，换档换 ID。实验组查空后写入 30 秒空标记。初始并发可能在标记写入前同时穿透。\n\n'
        else:
            body+='两边都保留空值缓存。每次访问新的无效 ID，按档位隔开起点。布隆过滤器从实际主键构建，使用 2²⁴ 个逻辑位和 7 次散列，JVM 实际内存还受 BitSet 扩容影响。可能误判为存在，后续仍要查库。\n\n'
        body+=f"**{summary}**。{impact(x,y)}\n\n本节有效 QPS 为每秒返回预期 404 的请求数，其他状态都算失败。每万请求 SQL 按总尝试数归一化。\n\n"
        pairs=[[side[key+str(n)] for side in both] for n in [8,32,128]]
        body+=tab(head+' 每万请求SQL 过滤数',[fields(r)+[q(r['sql10000']),r['filtered']] for pair in pairs for r in pair])
        body+='\n'+tab('并发 处理QPS变化 P95变化 每万请求SQL变化',[[x['workers'],pct(x['qps'],y['qps']),pct(x['p95'],y['p95']),pct(x['sql10000'],y['sql10000'])] for x,y in pairs])
        if i==3:
            build_ms=json.loads((folder(s)/'pairs/D5/hot1.json').read_text())['before'].get('pairs_bloom_build_ms')
            if build_ms is not None:
                body+=f"\n[启动阶段](pairs/D5/hot1.json)扫描主键并构建位图耗时 {build_ms:,.1f} ms。主键扫描发生在压测前，未计入每万次请求的 SQL。该时间没有包含整个 Spring Boot 启动过程。\n"
            body+=f"\n过滤器共拦截 {sum(r['filtered'] for _,r in pairs):,} 次。误判后查库 {sum(r['sql'] for _,r in pairs):,} 次。新增 ID 必须在可见前同步更新过滤器，或在重建时绕过过滤器。\n"
    elif i==4:
        tag='burst3'
        groups=[[side['burst'+str(k)] for k in range(1,6)] for side in both]
        x,y=[sum(r['sql'] for r in group) for group in groups]
        summary=f'5 次冷键突发累计 SQL {x} → {y}（{pct(x,y)}）'
        body=f"""## 热点失效专项

**{summary}**。每次换一个从未访问的有效 ID，128 个 worker 合计发 128 次请求。以 SQL 数及成功率为主，短突发的瞬时 QPS 不能代表持续吞吐。租约有效期 5 秒，获取后复查，释放时校验令牌。等待方每隔 5 ms 重新读取，最多循环 25 次，超出返回 503。

"""+table([r for pair in zip(*groups) for r in pair])
        body+='\n'+tab('组别 SQL总数 200总数 失败总数 五轮P95中位数',[[g[0]['stage'],sum(r['sql'] for r in g),sum(r['ok'] for r in g),sum(r['errors'] for r in g),stats.median(r['p95'] for r in g)] for g in groups])
        fails=[sum(r['errors'] for r in group) for group in groups]
        if sum(fails):
            body+=f"\n两组合计分别有 {fails[0]} 和 {fails[1]} 个非 200 请求。失败请求可能未到达服务端，SQL 节省比例没有校正这一影响。单凭网络错误码不能定位到 Redis 锁。\n"
    elif i==5:
        tag='expiry'
        def distribution(stage):
            values=list(map(int,(folder(s)/'pairs'/stage/'expiry.txt').read_text().split()))
            assert len(values)==1000 and min(values)>0
            return [f'[{stage}](pairs/{stage}/expiry.txt)',len(values),round((max(values)-min(values))/1000,3),max(collections.Counter(t//1000 for t in values).values())]
        x,y=map(distribution,(u,v))
        summary=f'单个自然秒内最多到期键 {x[-1]} → {y[-1]}（{pct(x[-1],y[-1])}）'
        body=f"""## 集中过期专项

**{summary}**。原始 TTL 从固定 120 秒改为 90–150 秒均匀随机，均值保持一致。按 Redis PEXPIRETIME 记录实际绝对到期毫秒时间。

{tab('版本 键数 到期跨度秒 单秒最多到期',[x,y])}
为了在短时间内观察集中失效，把两组到期时间按相同的 10 倍速度压缩到第 4.5 秒附近，再以 32 并发跑 9 秒。这是加速专项，不能外推到真实 120 秒的尾延迟。{impact(left[tag],right[tag])}

{table([left[tag],right[tag]])}
"""
    else:
        tag='down';x,y=left[tag],right[tag]
        summary=f"Redis 离线 SQL {x['sql']:,} → {y['sql']:,}（{pct(x['sql'],y['sql'])}），失败 {x['errors']} → {y['errors']}"
        body=f"""## Redis 故障专项

**{summary}**。{impact(x,y)}

两组都在 Redis 访问失败后短暂绕过缓存 2 秒。实验组再用信号量把每实例详情回源并发限制为 6，超过返回 503。目标均为 2,000 RPS。healthy 为故障前，down 为停机后 6 秒，恢复 Redis 后等 3 秒再测 recovery 5 秒和 restored 3 秒。

{table([side[key] for key in ['healthy','down','recovery','restored'] for side in both])}
本次 LoadLab 在限速模式中按 10 ms 批量投放，2,000 RPS 相当于每批最多 20 个请求，可能在瞬间超过 6 个回源名额。单轮实际发出量可能低于目标，见状态分布。快速拒绝也进入分位数。数据库查询减少可能来自拒绝请求，需结合成功率判断。若无保护时数据库仍能承担本次负载，不能据此推荐该阈值。未测写入隔离效果。

每个 HTTP 200 对应的 SQL 数分别为 {x["sql"]/max(x["ok"],1):.2f} 和 {y["sql"]/max(y["ok"],1):.2f}。成功率变化为 {(y["rate"]-x["rate"])*100:+.2f} 个百分点。
"""
    if i not in (1,7):body+='\n'+hotspot+'\n热点命中路径很少触发本项机制。热点差异含运行波动，应优先依据专项指标判断。\n'
    return intro+body+pics(u,v,tag),summary

def generate(s):
    target=folder(s);d=read(s)
    name,route,column=services[s]
    basecount='1,213,254' if s=='catalog' else '1,000,000'
    limitations={'catalog':'商品名称和价格允许多长时间的旧读，取决于业务。结算时必须再次核价。','inventory':'此处只读展示库存。实际扣减需要数据库条件更新、版本控制与幂等，不能按缓存值承诺有货。','order':'此处使用模拟订单。真实系统在读缓存之前还需校验用户与租户权限，状态变更要使缓存失效。'}[s]
    nav=' · '.join(f'[{services[m][0]}](../../{m}-service/performance-test/README.md)' for m in services)
    text=f"""# {name}详情 · 单策略对照实验

`GET /{route}/{{{column}}}` · [预置 {basecount} 条记录](pairs/seed.txt) · 单机 LoadLab

[压测总结](SUMMARY.md) · [详细报告](DETAILS.md) · {nav} · [三服务总表](../../scripts/detail-pairs/RESULTS.md) · [各档并发与延迟](tables.md) · [CSV](measurements.csv) · [构建与复现](../../scripts/detail-pairs/README.md)

## 各策略解决了什么问题

每行是相邻两个版本的独立对照。点击策略查看原始样本、两组延迟、失败数、专项指标和 LoadLab 截图。QPS 比较使用成功请求，穿透专项用预期 404。下降或没有改善也会保留。

"""
    summary=[]
    for i in range(1,len(d)):
        body,brief=compare(s,i,d)
        (target/filename(i)).write_text(body)
        summary.append([f'[{title(i)}]({filename(i)})',brief])
    if (target/'failover/standby.json').exists():
        from ha_report import build
        summary.append(['[备用实例切换](failover.md)',build(s)])
    text+=tab('单项变化 核心观测',summary)
    text+='\n## 热点集吞吐与延迟\n\n每版在 1–512 并发中取单轮最高成功 QPS，右侧是各自候选档三轮的中位轮，两组各自使用同一轮的并发和 P95。延迟单位 ms。中位轮按 QPS 选取。失败数来自峰值轮。\n\n'
    rows=[]
    for i,(v,stage) in enumerate(d.items()):
        r=peak(stage);m=median(stage)
        rows.append([v+' '+names[i],r['workers'],q(r['qps']),r['p95'],r['p99'],r['errors'],m['workers'],q(m['qps']),m['p95'],m['p99']])
    text+=tab('版本 峰值并发 最高QPS P95 P99 失败 中位轮并发 中位轮QPS P95 P99',rows)
    text+='\n## 同一并发的横向核对\n\n固定 64 并发，循环访问 1,000 个已存在的 ID。每档只测 3 秒，未验证长时间容量。\n\n'+table([stage['hot64'] for stage in d.values()])
    text+='\n## 数据质量与边界\n\n冷启动的错误保留在预热轮。若热点阶段仍出现 SQL，该窗口就包含回源。下表累计全部 8 档与两次复测，预热失败另列。\n\n'
    text+=tab('阶段 预热失败 热点非200 热点SQL 复测三轮最低符合率',[[v,stage['warm']['errors'],sum(r['errors'] for r in ladder(stage)+rounds(stage)[1:]),sum(r['sql'] for r in ladder(stage)+rounds(stage)[1:]),f"{min(r['rate'] for r in rounds(stage)):.3%}"] for v,stage in d.items()])
    text+=f'\n## 适用范围\n\n{limitations}这些只读实验以不可变测试数据为前提。它们不能证明写入能力、多机规模、全年可用率或百万用户并发。\n'
    (target/'README.md').write_text(text)
    lines=f'# {name}详情 · 全部轮次\n\n[单策略对照](README.md) · [原始数据](pairs/)\n\n延迟均为毫秒。wait 为获取连接的平均耗时，JDBC 为每次执行平均耗时，HTTP 为接口服务端平均耗时。无 SQL 时前两项显示 0。热身和专项不参与热点峰值。\n'
    allrows=[]
    for v,stage in d.items():
        tri=rounds(stage)
        ordered=[stage['warm']]+ladder(stage)+tri[1:]
        ordered+=[r for k,r in sorted(stage.items()) if r not in ordered]
        allrows+=ordered
        lines+=f'\n## {v} · {names[steps.index(v)]}\n\n[构建及响应校验](pairs/{v}/passed.txt) · 复测 {tri[0]["workers"]} 并发，三轮成功 QPS 范围 {q(min(r["qps"] for r in tri))}–{q(max(r["qps"] for r in tri))}。\n\n'
        lines+=tab(head+' wait JDBC HTTP',[fields(r)+[r['wait_ms'],r['db_ms'],r['server_ms']] for r in ordered])
    (target/'tables.md').write_text(lines)
    with (target/'measurements.csv').open('w',newline='') as f:
        w=csv.DictWriter(f,fieldnames=list(allrows[0]))
        w.writeheader();w.writerows(allrows)
    if list(d)==steps and (target/'failover/standby.json').exists():
        from publication import describe
        describe(s,d)
    print(s,len(allrows),list(d))
if __name__=='__main__':
    for s in sys.argv[1:] or services:generate(s)
