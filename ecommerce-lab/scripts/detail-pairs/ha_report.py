from report import *
def build(s):
    path=folder(s)
    data=[json.loads((path/'failover'/(name+'.json')).read_text()) for name in ['single','standby']]
    rows=[]
    for test in data:
        r=test['loadlab']
        assert r['State']=='done' and r['Active']==0
        assert test['sha256']==json.loads((path/'pairs/D9/passed.txt').read_text())['jar']
        after=[pt for pt in r['Series'] if pt['Second']>=4]
        rows.append([f"[{test['mode']}](failover/{test['mode']}.json)",round(test['signalTime'],3),r['Count'],r['Success'],r['Count']-r['Success'],f"{100*r['Success']/r['Count']:.2f}%",q(r['Success']/r['Elapsed']),r['P95'],r['P99'],sum(pt['Count']-pt['Failed'] for pt in after),r['Codes']])
    x,y=rows
    summary=f"退出主实例，9 秒内失败 {x[4]:,} → {y[4]:,}（{pct(x[4],y[4])}）"
    seconds=[]
    for t in range(9):
        values=[]
        for case in data:
            pt=next((p for p in case['loadlab']['Series'] if p['Second']==t),dict(Count=0,Failed=0))
            values+=[pt['Count']-pt['Failed'],pt['Failed']]
        seconds.append([str(t)+'–'+str(t+1)]+values)
    page=f"""# {services[s][0]}详情 · 是否启用备用实例切换

[服务报告](README.md) · [代理实现](../../scripts/detail-pairs/switch.go) · [故障脚本](../../scripts/detail-pairs/ha.py)

**{summary}**。有效吞吐从 {x[6]} 到 {y[6]} QPS。退出信号时间以发信号前最后一次 LoadLab 状态为准。P95、P99 单位为毫秒，包含快速失败。

{tab('组别 信号秒 请求 200 失败 成功率 成功QPS P95 P99 满4秒后成功数 状态',rows)}
## 每秒请求完成情况

{tab('时间段（秒） 关闭成功 关闭失败 开启成功 开启失败',seconds)}
两组都启动两份相同的 D9 JAR，通过本机反向代理访问主实例。各实例先以 1,000 RPS 预热 3 秒。正式请求 32 并发上限、目标 1,000 RPS、持续 9 秒。压测约第 3 秒向本脚本启动的主 JVM 发送 SIGTERM，不重启主实例。代理每 100 ms 探测一次主实例详情，超时 200 ms。single 始终指向原实例。standby 在首次探测失败时将后续请求切到已预热的备用实例，验证响应来源与内容。

实验反映本次有序退出过程中的失败请求量，每组仅跑一次。成功率取决于故障发生时点与观察窗口。没有模拟整机掉电、网络分区或数据库故障。两实例共享宿主机、数据库和 Redis，代理自身仍是单点。生产配置还要处理探针误判、备用健康检查、恢复回切与跨机冗余。

![主实例退出，关闭切换](screenshots/HA-single.png)

![主实例退出，开启切换](screenshots/HA-standby.png)
"""
    (path/'failover.md').write_text(page)
    return summary
if __name__=='__main__':
    for s in services:print(s,build(s))
