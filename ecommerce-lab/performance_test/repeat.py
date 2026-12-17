import json,sys
rows=[r for r in map(json.loads,open(sys.argv[1])) if r['mode']=='page' and r['ok']==r['n']]
best=sorted(rows,key=lambda r:r['qps'],reverse=True)[:2]
for i in range(2):
 for r in best[::1 if not i else -1]:print(r['c'])
