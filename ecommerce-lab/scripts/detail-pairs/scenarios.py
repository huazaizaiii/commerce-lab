import subprocess as sp,time
from pathlib import Path
def test(stage,run,hot,prefix):
    out=Path('../../'+run.__globals__['mod']+'-service/performance-test/pairs')/stage
    def redis(script):
        return sp.check_output(['docker','compose','exec','-T','redis','redis-cli','--raw','EVAL',script,'0',prefix],text=True)
    hot()
    if stage in ('D3','D4'):
        for c in [8,32,128]:
            run('repeat'+str(c),c,3,target=str(8000000+c))
    if stage in ('D4','D5'):
        for c in [8,32,128]:
            run('unique'+str(c),c,3,target='{{index}}',start=10000000+c*100000)
    if stage in ('D5','D6'):
        for i in range(1,6):
            run('burst'+str(i),128,4,target=str(850000+i),limit=128)
    if stage in ('D6','D7'):
        stamps=redis('local a={} for i=1,1000 do table.insert(a,redis.call("pexpiretime",ARGV[1]..i)) end return a')
        assert len(stamps.split())==1000 and min(map(int,stamps.split()))>0
        (out/'expiry.txt').write_text(stamps)
        # Replay the observed expiry spacing at 10x speed around the same midpoint.
        redis('local t=redis.call("time"); local now=t[1]*1000+math.floor(t[2]/1000); local a={} for i=1,1000 do local k=ARGV[1]..i; a[i]=redis.call("pexpiretime",k) end local mid=(math.min(unpack(a))+math.max(unpack(a)))/2; for i=1,1000 do redis.call("pexpireat",ARGV[1]..i,now+4500+math.floor((a[i]-mid)/10)) end return 1')
        run('expiry',32,9)
    if stage in ('D7','D8','D9'):
        run('healthy',32,3,rate=2000)
        try:
            sp.run(['docker','compose','stop','redis'],check=True)
            run('down',64,6,rate=2000)
        finally:
            sp.run(['docker','compose','start','--wait','redis'],check=True)
        time.sleep(3)
        run('recovery',32,5,rate=2000)
        run('restored',32,3,rate=2000)
