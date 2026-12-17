import json, statistics as st, pathlib, csv, collections
from pathlib import Path
names=['原始 CRUD','MySQL 价格排序索引','SQL 分页锚点与精确总数','连接池与线程池','Redis 页缓存','穿透、击穿和雪崩保护','限流与降级','本地与 Redis 多级缓存']
def load(path):
    return [json.loads(x) for x in Path(path).read_text().splitlines() if x]
def delta(a,b):
    return f'{(a/b-1)*100:+.1f}%' if b else '—'
def peak(rows):
    return max(rows,key=lambda x:x['qps'])
def aggregate(rows):
    grouped=collections.defaultdict(list)
    for r in rows:grouped[r['c']].append(r)
    out=[]
    for c,points in sorted(grouped.items()):
        item=sorted(points,key=lambda x:x['qps'])[len(points)//2].copy()
        item.update(reps=len(points),lo=min(p['qps'] for p in points),hi=max(p['qps'] for p in points))
        out.append(item)
    return out
class Stage:
    def __init__(self,i):
        self.i=i
        self.name=names[i]
        self.logs=load(f'raw/v{i}.jsonl')
        self.pages=[r for r in self.logs if r['mode']=='page']
        self.curve=aggregate(self.pages)
        self.single=peak(self.pages)
        self.best=peak([r for r in self.curve if r['reps']==3 and r['ok']==r['n']])
        self.crud=load(f'raw/crud-{i}.jsonl')
        self.crudpeaks={m:peak([p for p in self.crud if p['mode']==m]) for m in ['create','read','update','delete']}
    def other(self,mode):return [p for p in self.logs if p['mode']==mode]
if __name__=='__main__':
    for i in range(8):
        if not Path(f'raw/best-{i}.txt').exists():break
        try:s=Stage(i)
        except (FileNotFoundError,ValueError):break
        print(i,[(r['c'],round(r['qps'],1),r['ok']==r['n']) for r in s.curve],s.best['c'])
        print('CRUD',[(m,v['c'],round(v['qps'])) for m,v in s.crudpeaks.items()])
