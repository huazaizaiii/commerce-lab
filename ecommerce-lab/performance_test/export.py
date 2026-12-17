from results import *
import sys
runs=[Stage(i) for i in range(int(sys.argv[1]) if len(sys.argv)>1 else 8)]
Path('samples.js').write_text('const samples='+json.dumps([vars(s) for s in runs],ensure_ascii=False)+';\n')
with open('raw/all.csv','w',newline='') as f:
 fields='stage mode start c sec n ok qps avg p50 p95 p99 codes sources'.split()
 w=csv.DictWriter(f,fieldnames=fields)
 w.writeheader()
 for s in runs:
  for r in s.logs+s.crud:
   w.writerow(dict(r,codes=json.dumps(r['codes']),sources=json.dumps(r['sources'])))
