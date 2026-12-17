"""Retain only Hikari timeout messages from this measurement run; no host paths."""
from pathlib import Path
from report import services,folder,steps
for v in steps:
    runlog=Path('.build',v+'.log')
    if not runlog.exists():continue
    lines=runlog.read_text().splitlines()
    if len(lines)<2:continue
    work=Path(lines[1])
    if not work.name.startswith('pairs-lab-'):continue
    for mod in services:
        target=folder(mod)/'pairs'/v
        source=work/(mod+'.log')
        if not (target/'passed.txt').exists() or not source.exists():continue
        found=[]
        for line in source.read_text().splitlines():
            if ' ERROR ' in line:stamp=line.split()[0]
            if line.startswith('java.sql.SQLTransientConnectionException: HikariPool-') and 'request timed out' in line:
                found.append(stamp+' '+line)
        if found:
            (target/'pool-timeouts.txt').write_text('\n'.join(found)+'\n')
            print(mod,v,len(found))
