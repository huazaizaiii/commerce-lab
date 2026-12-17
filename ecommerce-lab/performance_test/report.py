from results import *
import re,hashlib
stages=[Stage(i) for i in range(8)]
def table(cols,rows):
    return '\n|'+'|'.join(cols.split())+'|\n|'+ '---|'*len(cols.split())+'\n'+''.join('|'+'|'.join(map(str,row))+'|\n' for row in rows)+'\n'
def latency(r):
    return [r['c']]+[f"{r[k]:,.2f}" for k in ['qps','avg','p50','p95','p99']]+[f"{r['ok']:,}/{r['n']:,}"]
def source(r,key):return r['sources'].get(key,0)
def name(s):return f'[V{s.i} {s.name}](V{s.i}.md)'
def rel(s,key='qps'):
    return delta(s.best[key],stages[s.i-1].best[key]) if s.i else '基线'
def fast(s):
    return max([r for r in s.curve if r['ok']==r['n'] and r['p95']<=200],key=lambda r:r['qps'],default=None)
def pool(s):
    ms={}
    for row in Path(f'raw/v{s.i}.prom').read_text().splitlines():
        m=re.search(r'commerce_stage_seconds_(sum|count)\{.*outcome="ok",stage="(.*?)",uri="/products/page"\} (.*)',row)
        if m:ms[m[2],m[1]]=float(m[3])
    return [f"{1000*ms[k,'sum']/ms[k,'count']:.2f}" if ms.get((k,'count')) else '—' for k in ['delay','acquire','count','page','sql','app','write']]
columns='并发 有效QPS 平均ms P50ms P95ms P99ms 有效/全部'
actions=dict(create='新增',read='详情',update='修改',delete='删除')
crud='''# 商品 CRUD 对照

独立短测，按动作分别展示各阶段最高有效 QPS 所在档，尾延迟仅统计成功请求。每档发压 2 秒再等在途请求完成。320 为最后一档，若该档仍在上涨，只能视为已测下界。分页路径以外未加 Redis 或本地缓存。服务重启、磁盘刷写及 JVM 热身可以带来波动，不能把所有波动算成优化收益。
'''
for key,label in actions.items():
    crud+='\n## '+label+'\n'
    crud+=table('阶段 '+columns+' 环比',[[name(s)]+latency(s.crudpeaks[key])+[delta(s.crudpeaks[key]['qps'],stages[s.i-1].crudpeaks[key]['qps']) if s.i else '—'] for s in stages])
Path('CRUD.md').write_text(crud)
summary='''## 默认深分页 · 复测峰值

按首轮有效请求占比 100% 的前两档并发各补测两轮，以每档三轮有效 QPS 中位数对应的真实一轮为样本，选中位轮仍全有效且吞吐更高的一档。环比以紧邻的上一阶段为基准。P95 环比为负表示延迟下降。并发不同时，两个峰值的延迟不能解释为同负载下的加速比。

'''
summary+=table('阶段 '+columns+' QPS环比 P95环比',[[name(s)]+latency(s.best)+[rel(s),rel(s,'p95')] for s in stages])
summary+='''## 单轮最高有效 QPS

包含所有候选并发及复测轮次。这里同时列出峰值轮次的未计入量，方便识别用错误、降级或排队换来的表面吞吐。三秒是超时上限，计入 QPS 的响应必须校验通过。

'''
summary+=table('阶段 '+columns+' 环比 降级 其余未计入',[[name(s)]+latency(s.single)+[delta(s.single['qps'],stages[s.i-1].single['qps']) if s.i else '—',source(s.single,'stale'),s.single['n']-s.single['ok']-source(s.single,'stale')] for s in stages])
summary+='''## 相同并发与低延迟档位

4 并发是八个阶段都有的测点。右侧为示例目标，即在中位轮或单轮样本中，P95 ≤ 200 ms 且所有请求均有效时的最高实测吞吐。这个门槛用于对比，未约定为业务 SLA。

'''
def control(s):
    r=next(x for x in s.curve if x['c']==4); f=fast(s)
    return [name(s),f"{r['qps']:.2f}",f"{r['p95']:.2f}"]+([f['c'],f"{f['qps']:.2f}",f"{f['p95']:.2f}"] if f else ['—']*3)
summary+=table('阶段 4并发QPS 4并发P95ms 达标并发 达标QPS 达标P95ms',[control(s) for s in stages])
summary+='''## 服务器阶段计时

来自各阶段分页测试结束时的 Prometheus 原始快照。单位为每次成功阶段调用的平均毫秒数，包含预热和不同并发档，V0、V1 也含价格测试。SQL 改写后无 OFFSET，锚点定位和范围读取都落入「其他 SQL」。缓存命中时不会获取数据库连接。各项分母不同，不可直接相加。应用处理包括 Redis 等待、反序列化和 Java 逻辑。

'''
summary+=table('阶段 延迟 获取连接 COUNT OFFSET 其他SQL 应用处理 响应写出',[[name(s)]+pool(s) for s in stages])
Path('summary.md').write_text('# 分页容量对比\n\n'+summary)
for s in stages:
    i=s.i;b=s.best
    detail=f'''# V{i} · {s.name}

[返回总报告](README.md) · [分页原始数据](raw/v{i}.jsonl) · [CRUD 原始数据](raw/crud-{i}.jsonl) · [服务指标](raw/v{i}.prom)

![V{i} 测试看板](screenshots/v{i}.png)

复测峰值 **{b['qps']:,.2f} QPS**，并发 {b['c']}，P95 {b['p95']:.2f} ms。QPS 环比 {rel(s)}。该档三轮 QPS 范围 {b['lo']:.2f}–{b['hi']:.2f}。

## 分页全部轮次

同一并发重复出现表示复测。其余未计入包含请求失败、校验不通过或非 2xx，详见 JSONL 的 codes。接近 0 的延迟不能用于解读没有成功样本的轮次。
'''
    detail+=table('开始时间 '+columns+' 降级 其余未计入',[[r['start'][11:19]]+latency(r)+[source(r,'stale'),r['n']-r['ok']-source(r,'stale')] for r in s.pages])
    detail+='## CRUD 阶梯\n'+table('操作 '+columns,[[actions[r['mode']]]+latency(r) for r in s.crud])
    if i<2:detail+='## 按价格倒序第一页\n'+table(columns,[latency(r) for r in s.other('price')])
    if i>=4:
        detail+='## 保护场景\n\n空页与 64 页轮询各发压 2 秒。单键失效为 128 请求各发一次，共 3 轮，瞬时 QPS 不代表稳态容量。\n'
        detail+=table('场景 '+columns+' 回源 Redis 合并 L1 降级',[[dict(empty='空页',many='轮询',burst='失效')[r['mode']]]+latency(r)+[source(r,k) for k in ['db','redis','merged','local','stale']] for r in s.logs if r['mode']!='page'])
    Path(f'V{i}.md').write_text(detail)
