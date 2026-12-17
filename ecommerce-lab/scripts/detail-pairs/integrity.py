"""Validate report links, coverage and timestamps for all arms and raw checks."""
from report import *
from datetime import datetime,timedelta
import re
events=[]
for s in services:
    for p in list(folder(s).glob('pairs/*/*.json'))+list(folder(s).glob('failover/*.json')):
        r=json.loads(p.read_text())['loadlab']
        begin=datetime.fromisoformat(re.sub(r'\.(\d+)',lambda m:'.'+m[1][:6].ljust(6,'0'),r['Started']))
        events.append((begin,begin+timedelta(seconds=r['Elapsed']),s,p.parent.name,p.stem))
for a,b in zip(sorted(events),sorted(events)[1:]):
    assert a[1]<=b[0],(a,b)
for path in [Path('README.md'),Path('RESULTS.md')]:
    for dest in re.findall(r'\]\(([^)]+)\)',path.read_text()):
        if not dest.startswith('http'):assert Path(dest).exists(),dest
print('Validated sequential intervals and overview links',len(events))
