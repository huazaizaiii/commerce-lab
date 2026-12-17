"""Two comparable panels for first-pass hotspot throughput and latency."""
from math import ceil
from report import grid,folder,services,ladder

def draw(s, data):
    colors={'D0':'#586880','D3':'#1b65be','D8':'#bc570f','D9':'#008366'}
    labels=['直连 MySQL','Redis','回源保护','多级缓存']
    series={v:ladder(data[v]) for v in colors}
    svg=['<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1080 440" font-family="system-ui,sans-serif" font-size="14" fill="#203349">',
         '<title>'+services[s][0]+'详情首轮热点阶梯</title>',
         '<rect width="1080" height="440" rx="16" fill="#f7f9fc"/>']
    for i,(v,color) in enumerate(colors.items()):
        x=150+i*216
        svg.append(f'<circle cx="{x}" cy="35" r="5" fill="{color}"/><text x="{x+12}" y="40" font-weight="600">{v} {labels[i]}</text>')
    for j,(key,title,quantum) in enumerate([('qps','成功 QPS',5000),('p95','P95 延迟（ms）',10)]):
        x=82+534*j
        ceiling=ceil(max(r[key] for a in series.values() for r in a)/(5*quantum))*5*quantum
        svg.append(f'<text x="{x}" y="86" font-size="19" font-weight="700">{title}</text>')
        for tick in range(6):
            y=350-tick*48
            svg.append(f'<path d="M{x} {y}h420" stroke="#dbe3ec"/><text x="{x-10}" y="{y+5}" text-anchor="end">{ceiling*tick//5:,}</text>')
        for i,n in enumerate(grid):
            svg.append(f'<text x="{x+60*i}" y="377" text-anchor="middle">{n}</text>')
        for v,rows in series.items():
            points=[(x+60*i,350-240*r[key]/ceiling,r) for i,r in enumerate(rows)]
            coords=' '.join(f'{a},{b:.2f}' for a,b,r in points)
            svg.append(f'<polyline points="{coords}" fill="none" stroke="{colors[v]}" stroke-width="2.7"/>')
            for a,b,r in points:
                svg.append(f'<circle cx="{a}" cy="{b:.2f}" r="4" fill="{colors[v]}"><title>{v} · {r["workers"]} 并发 · {r[key]:,.1f}</title></circle>')
    svg.append('<text x="540" y="415" text-anchor="middle">LoadLab 并发档位 · 每档 3 秒 · 1,000 个热点 ID · 不含复测</text></svg>')
    (folder(s)/'curves.svg').write_text('\n'.join(svg))
