"""Publish two self-contained views for each completed service run."""
import json
from collections import Counter
from report import services, folder, steps, names, filename, read, peak, median, tab, q, pct, link, grid

STRATEGIES = [
    ('D0 → D3', 'Redis 缓存', 'QPS、延迟、数据库压力'),
    ('D3 → D4', '空值缓存', '重复无效 ID 穿透'),
    ('D4 → D5', '布隆过滤器', '大量不同无效 ID 穿透'),
    ('D5 → D6', '分布式锁', '热点缓存击穿'),
    ('D6 → D7', '随机 TTL', '缓存集中失效'),
    ('D7 → D8', '回源限流与降级', 'Redis 故障时的数据库压力'),
    ('D8 → D9', '本地缓存与多级缓存', '热点吞吐、缓存命中率'),
    ('单实例路由 → 主备切换', '实例故障转移', '故障期间失败请求数'),
]

def endpoint(s):
    _, path, key = services[s]
    return 'GET /'+path+'/{'+key+'}'

def load(path):
    return json.loads(path.read_text())['loadlab']

def expiry_limit(base, version):
    times=(base/'pairs'/version/'expiry.txt').read_text().split()
    return max(Counter(int(t)//1000 for t in times).values())

def describe(s, data):
    from curves import draw
    draw(s,data)
    path=folder(s)
    name=services[s][0]
    count=int((path/'pairs/seed.txt').read_text().splitlines()[1].split()[1])
    ha=[load(path/'failover'/(mode+'.json')) for mode in ('single','standby')]
    fails=[r['Count']-r['Success'] for r in ha]
    peaks={v:peak(d) for v,d in data.items()}
    a,b=peaks['D0'],peaks['D9']
    first=load(path/'pairs/D0/warm.json')['Started']
    end=ha[1]['Started']
    period=first[:10]+' '+first[11:19]+' 至 '+end[:10]+' '+end[11:19]
    perf=[]
    def add(label,x,y,unit,precision=0):
        def fmt(n):
            return f'{n:,.{precision}f} {unit}'
        perf.append([label,fmt(x),fmt(y)])
    add('Redis 缓存，最高成功 QPS',a['qps'],peaks['D3']['qps'],'QPS')
    add('空值缓存，每万次重复无效请求查库',*[data[v]['repeat32']['sql10000'] for v in ['D3','D4']],'次',1)
    add('布隆过滤器，每万次不同无效请求查库',*[data[v]['unique32']['sql10000'] for v in ['D4','D5']],'次',1)
    add('分布式锁，五组冷键累计查库',*[sum(data[v]['burst'+str(i)]['sql'] for i in range(1,6)) for v in ['D5','D6']],'次')
    add('随机 TTL，单秒最多到期键',*[expiry_limit(path,v) for v in ['D6','D7']],'个')
    x,y,z=[data[v]['down'] for v in ['D7','D8','D9']]
    add('回源限流与降级，Redis 停机 6 秒内查库',x['sql'],y['sql'],'次')
    add('同一停机窗口，失败请求',x['errors'],y['errors'],'次')
    add('本地缓存，最高成功 QPS',peaks['D8']['qps'],b['qps'],'QPS')
    add('主备切换，9 秒故障窗口内失败请求',*fails,'次')
    strategy_rows=[]
    for i,(group,change,metric) in enumerate(STRATEGIES,1):
        doc=filename(i) if i<8 else 'failover.md'
        strategy_rows.append([f'[{group}]({doc})',change,metric])
    peakrows=[]
    for v in ('D0','D3','D8','D9'):
        r=peaks[v]
        peakrows.append([v+' '+names[steps.index(v)],r['workers'],f"{r['qps']:,.0f}",r['p95'],r['p99'],r['errors']])
    base64,final64=[data[v]['hot64'] for v in ('D0','D9')]
    hit=median(data['D9'])
    gate_note=('成功率下降，减少的 SQL 包含被拒绝的请求，不宜直接采用此阈值。' if y['rate']<x['rate'] else '两组负载的实际请求数见专项报告。')
    summary=f"""# {name}详情接口压测总结

`{endpoint(s)}` · [详细报告](DETAILS.md) · [逐轮数据](tables.md) · [原始 CSV](measurements.csv)

## 一、压测结果

单机 LoadLab，隔离库[共 {count:,} 条记录](pairs/seed.txt)，循环访问 1,000 个有效 ID。各轮开始时间覆盖 {period}（北京时间）。关闭人工延迟。下表为观测到的单轮峰值，延迟单位 ms。

{tab('版本 并发 最高成功QPS P95 P99 失败数',peakrows)}
固定 **64 并发** 时，D0 到 D9 的成功吞吐从 **{q(base64['qps'])}** 变为 **{q(final64['qps'])} QPS**（{pct(base64['qps'],final64['qps'])}），P95 从 {base64['p95']} 变为 {final64['p95']} ms。各档仅 3 秒，另对候选档复测两次，不能作为长期容量承诺。

## 二、每个优化策略独立对比

本服务包含以下八份报告，点击对照组可查看各轮数据和截图。

{tab('对照组 新增策略 主要观察指标',strategy_rows)}
## 三、{name}服务的实际优化效果

{tab('优化策略 优化前 优化后',perf)}
无效 ID 专项取 32 并发，以预期 404 为有效结果。每万请求查库数已按总尝试数归一化。冷键共 5 组，每组 128 个请求。单秒到期键按实际时间戳统计。

- D9 候选并发的三轮中位样本为 [{q(hit['qps'])} QPS](pairs/D9/{hit['label']}.json)，并发 {hit['workers']}，P95 {hit['p95']} ms，L1 命中率 {hit['local']/hit['count']:.2%}。
- Redis 停机时，限制回源并发前后的成功率分别为 {x['rate']:.2%} 和 {y['rate']:.2%}。{gate_note}再增加 L1 后为 {z['rate']:.2%}。
- 主备切换只验证同一宿主机上主 JVM 有序退出。故障窗口内成功率从 {ha[0]['Success']/ha[0]['Count']:.2%} 变为 {ha[1]['Success']/ha[1]['Count']:.2%}，未验证跨机容灾。
"""
    evidence=[]
    for v in steps:
        log=path/'pairs'/v/'pool-timeouts.txt'
        if log.exists():
            evidence.append(f"- {v} 的应用日志记录了 {len(log.read_text().splitlines())} 次获取数据库连接超时。[查看连接池日志摘录](pairs/{v}/pool-timeouts.txt)。")
    if s=='inventory' and data['D0']['confirm1']['errors']:
        evidence.append(f"- D0 在 {data['D0']['confirm1']['workers']} 并发的[第一次复测](pairs/D0/confirm1.json)出现 {data['D0']['confirm1']['errors']} 个失败请求。复测的网络错误与服务器返回的 500 分开统计。")
    if evidence:summary+='\n'+'\n'.join(evidence)+'\n'
    (path/'SUMMARY.md').write_text(summary)
    details=f"""# {name}详情接口压测详细报告

[总结](SUMMARY.md) · [原始数据](pairs/) · [构建及实验设计](../../scripts/detail-pairs/README.md)

`{endpoint(s)}` · {count:,} 行 · {period}（各轮开始时间，北京时间）

## 测试方法

每阶段独立编译只读实验 JAR，以新 JVM 和新 Redis 键前缀启动。每轮 64 并发预热 4 秒，再按 1、8、16、32、64、128、256、512 各跑 3 秒。首轮中成功率至少 99.9% 且成功吞吐最高的并发档再测两次各 4 秒。LoadLab 超时 3 秒，成功 QPS 按真实耗时计算。负载为单机闭环，延迟包含失败，0 ms 表示小于 1 ms。

![成功 QPS 和 P95 变化曲线](curves.svg)

三轮中位结果与单轮最高值分别报告。下表每格为同一轮的成功 QPS 和 P95 毫秒，列为并发档位，均不含复测。

"""
    details+=tab('阶段 '+' '.join(map(str,grid)),[[v]+[f"{stage['hot'+str(c)]['qps']:,.0f} / {stage['hot'+str(c)]['p95']}" for c in grid] for v,stage in data.items()])
    details+='\n## 峰值复测\n\n'
    details+=tab('版本 单轮最高QPS 峰值并发 复测并发 三轮中位QPS 中位轮P95 中位轮P99 中位轮成功率 样本',[
        [v,q(peaks[v]['qps']),peaks[v]['workers'],r['workers'],q(r['qps']),r['p95'],r['p99'],f"{r['rate']:.3%}",link(r)] for v,r in [(v,median(stage)) for v,stage in data.items()]])
    details+='\n### 示例延迟目标下的吞吐\n\n从首轮 8 档中筛选成功率至少 99.9%、P95 不超过 20 ms 的样本。每版取其中成功 QPS 最高的一档。这只是用于比较的门槛，未经长期验证。\n\n'
    good=[]
    for stage in data.values():
        eligible=[stage['hot'+str(c)] for c in grid if stage['hot'+str(c)]['rate']>=.999 and stage['hot'+str(c)]['p95']<=20]
        if eligible:
            best=max(eligible,key=lambda r:r['qps'])
            good.append([link(best),best['workers'],q(best['qps']),best['p95'],best['p99'],best['errors']])
        else:good.append([stage['warm']['stage'],'—','—','—','—','—'])
    details+=tab('样本 并发 成功QPS P95 P99 失败数',good)
    if evidence:details+='\n### 异常记录\n\n'+'\n'.join(evidence)+'\n'
    windows=[r for v in steps[1:] for r in data[v].values() if r['label'].startswith(('hot','confirm')) and r['sql']]
    if windows:
        details+='\n### 热点读仍发生查库的窗口\n\n这些轮次保留在统计中，不能视为纯缓存命中。计数器可确认执行了 SQL，缺少逐请求追踪，无法区分缓存未命中、访问异常或其他回源原因。\n\n'
        details+=tab('样本 并发 SQL次数 总请求 成功QPS P95',[[link(r),r['workers'],r['sql'],r['count'],q(r['qps']),r['p95']] for r in windows])
    details+='\n## 八组专项分析\n\n'+tab('对照组 新增策略 主要观察指标',strategy_rows)
    for i in range(1,9):
        src=path/(filename(i) if i<8 else 'failover.md')
        lines=src.read_text().splitlines()
        details+='\n'+'\n'.join('#'+line if line.startswith('#') else line for line in lines if not line.startswith('[服务报告]'))+'\n'
    details+='\n## 附录 · 逐轮指标\n\n'+(path/'tables.md').read_text().split('\n',2)[-1].replace('\n## ','\n### ')
    (path/'DETAILS.md').write_text(details)

if __name__=='__main__':
    for service in services:
        describe(service,read(service))
