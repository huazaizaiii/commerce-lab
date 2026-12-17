from report import *
def generate_overview():
    data={s:read(s) for s in services}
    rows=[]; fixed=[]; examples=[]
    for s,d in data.items():
        name=services[s][0]
        ref=f'[{name}](../../{s}-service/performance-test/README.md)'
        for v in ['D0','D3','D9']:
            r=peak(d[v]);m=median(d[v])
            rows.append([ref,v,r['workers'],q(r['qps']),r['p95'],r['p99'],r['errors'],m['workers'],q(m['qps']),m['p95']])
        a,b,c=[d[v]['hot64'] for v in ['D0','D3','D9']]
        fixed.append([ref,q(a['qps']),q(b['qps']),q(c['qps']),pct(a['qps'],c['qps']),a['p95'],c['p95'],a['errors'],c['errors']])
        neg0,neg1=d['D4']['unique32'],d['D5']['unique32']
        examples.append(f"- {name}详情在 32 并发、无效 ID 不重复的 3 秒实验中，加入布隆过滤器后，每万次请求的 SQL 从 {q(neg0['sql10000'])} 次降至 {q(neg1['sql10000'])} 次。")
    pairs=[]
    for i in range(1,len(steps)):
        pairs.append([names[i]]+[f'[{compare(s,i,d)[1]}](../../{s}-service/performance-test/{filename(i)})' for s,d in data.items()])
    import ha_report
    pairs.append(['备用切换']+[f'[{ha_report.build(s)}](../../{s}-service/performance-test/failover.md)' for s in services])
    text=f"""# 三服务详情读取实验

[环境与复现](README.md) · [商品详情](../../catalog-service/performance-test/README.md) · [订单详情](../../order-service/performance-test/README.md) · [库存详情](../../inventory-service/performance-test/README.md)

在隔离库中批量导入 121 万商品、100 万订单和 100 万库存记录。通过 LoadLab 依次测试每个服务。每个单元格链接到一份独立对照，点开可查看同一策略开启前后的数据、请求状态和回放截图。

## 每项策略的专项收益

{tab('机制 商品 订单 库存',pairs)}
## 峰值与复测

延迟单位 ms。每版包含 8 档并发、两次复测。峰值和中位轮分别取各自样本的并发与延迟，失败数为峰值轮。只有在 1,000 个热点 ID 的闭环访问下才适用。

{tab('服务 版本 峰值并发 最高成功QPS P95 P99 失败 复测并发 中位QPS P95',rows)}
## 固定 64 并发

每档 3 秒。对照相同并发下的 200 QPS 和尾延迟，避免将最佳并发的变化当成同一负载的收益。

{tab('服务 D0直连 D3Redis D9多级 D0到D9 D0P95 D9P95 D0失败 D9失败',fixed)}
## 项目经历怎么写

> 设计三服务百万行模拟数据的单机压测实验，用 LoadLab 对商品、订单和库存详情进行 1–512 并发阶梯测试，按策略拆分缓存穿透、热点回源和批量失效场景，结合 JDBC 指标及 Redis、应用实例故障注入，评估吞吐、尾延迟和可用性。

可搭配下列专项中的一项，附完整原始记录链接。

"""+'\n'.join(examples)+"""

## 如何选策略

- 重复访问集中且允许短时旧读时，先看 Redis 能节省多少查库。L1 在热点集能装入时降低网络往返，但每个实例都要处理更新与失效。
- 相同无效 ID 重复访问适合短期空值。无效 ID 不断变化时比较布隆过滤器误判率和更新成本。不能凭过期过滤器拒绝合法新记录。
- 同一冷键并发到达时检查回源次数、锁等待与失败。多个键同时到期时按秒检查过期分布。二者解决不同的负载形态。
- Redis 故障时，优先给关键写入保留数据库余量。按接口实测容量设置并发上限，衡量拒绝成本。应用实例退出时，用冗余实例承接后续请求。
- 当查询工作集远大于内存、写入或跨机网络成为瓶颈时，本实验无法判断最佳方案。下一步可针对读副本延迟、按业务键分片、消息队列削峰、跨可用区故障转移分别设计写入与恢复实验。这里没有给未实测的策略标注收益。
"""
    (ROOT/'scripts/detail-pairs/RESULTS.md').write_text(text)
if __name__=='__main__':generate_overview()
