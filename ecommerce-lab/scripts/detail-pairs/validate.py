import re,csv
from report import *
def strict(p):
    def fail(x):raise ValueError((x,p))
    return json.loads(p.read_text(),parse_constant=fail)
def check(s):
    target=folder(s)
    d=read(s)
    assert list(d)==steps
    expected={'D3':3,'D4':6,'D5':8,'D6':6,'D7':5,'D8':4,'D9':4}
    hashes=set()
    for v,group in d.items():
        assert len(group)==11+expected.get(v,0),(s,v,len(group))
        hashes.add(strict(target/'pairs'/v/'passed.txt')['jar'])
        assert all(r['sql']==r['ok'] for r in ladder(d['D0']))
        for label,row in group.items():
            sample=strict(target/'pairs'/v/(label+'.json'))
            assert sample['loadlab']['Config']['Workers']==row['workers']
            if label.startswith('burst'):assert row['count']==128
            if v=='D5' and label.startswith('unique'):assert row['ok']==row['sql']+row['filtered']
        for n in [8,32,128]:
            for a,b,key in [('D3','D4','repeat'),('D4','D5','unique')]:
                x,y=[d[i][key+str(n)] for i in [a,b]]
                assert x['target']==y['target'] and x['start']==y['start']
    assert len(hashes)==8
    for arm in ['standby','single']:
        r=strict(target/'failover'/(arm+'.json'))['loadlab']
        assert r['State']=='done' and r['Count']==sum(r['Codes'].values())
    assert len(list(csv.DictReader((target/'measurements.csv').open())))==sum(map(len,d.values()))
    summary=(target/'SUMMARY.md').read_text()
    detail=(target/'DETAILS.md').read_text()
    assert '二、每个优化策略独立对比' in summary and '三、'+services[s][0]+'服务的实际优化效果' in summary
    for i in range(1,len(steps)):
        assert filename(i) in summary and filename(i) in detail
    assert 'failover.md' in summary and 'failover.md' in detail
    for v in ('D0','D3','D8','D9'):
        assert f"{peak(d[v])['qps']:,.0f}" in summary
    assert all(f"pairs/{v}/{label}.json" in detail for v in d for label in d[v])
    import xml.etree.ElementTree as xml
    xml.parse(target/'curves.svg')
    for page in target.glob('*.md'):
        for link in re.findall(r'\]\(([^)]+)\)',page.read_text()):
            if link.startswith(('http','#')):continue
            assert (target/link).exists(),(page,link)
    for parent,tag,sample in images([s]):
        path=parent/'screenshots'/(tag+'.png')
        assert path.stat().st_size>45000 and path.read_bytes()[:4]==b'\x89PNG'
    print(s,'PASS',sum(map(len,d.values())),'stage samples, 2 failover samples, links, hashes, CSV and screenshots')
for s in services:check(s)
