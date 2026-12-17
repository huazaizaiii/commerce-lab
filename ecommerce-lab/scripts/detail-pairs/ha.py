"""Stop only the primary JVM launched below, leave the same hot backup in both arms."""
import sys,os,socket,time,subprocess as sp,json,hashlib
from pathlib import Path
from urllib.request import urlopen
from contextlib import ExitStack
from uuid import uuid4
import run as driver
from report import folder,services
sp.run(['go','build','-o',driver.temp/'proxy','switch.go'],check=True)
for port in [18384,18385,19384,19385]:
    with socket.socket() as sock:
        sock.setsockopt(socket.SOL_SOCKET,socket.SO_REUSEADDR,1)
        sock.bind(('127.0.0.1',port))
def ready(url,digest,process):
    for _ in range(100):
        if process.poll()!=None:raise RuntimeError('fixture failed to start')
        try:
            with urlopen(url,timeout=3) as req:
                assert hashlib.sha256(req.read()).hexdigest()==digest
                return req.headers.get('X-Pairs-Upstream')
        except OSError:time.sleep(.25)
    raise RuntimeError('readiness timed out')
def start(base,seconds):
    driver.get(driver.control+'start',dict(Workers=32,Target=base+'{{id}}',Range=1000,Method='GET',Seconds=seconds,Rate=1000,Limit=0,Timeout=3000))
def finish():
    while True:
        time.sleep(.15)
        r=json.loads(driver.get(driver.control+'status'))
        if r['State']=='done':
            assert not r['Active']
            return r
        assert r['State']=='running'
with driver.process([driver.temp/'lab'],'go-ha',dict(os.environ,LOADLAB_PORTS='18381,18384,18385',GOMAXPROCS='4')):
    time.sleep(.5)
    for mod,(_,path,_) in services.items():
        jar=driver.build/'D9'/(mod+'-service.jar')
        base='http://127.0.0.1:18381/'+path+'/'
        target=folder(mod)/'failover'
        target.mkdir(exist_ok=True)
        evidence=json.loads((folder(mod)/'pairs/D9/passed.txt').read_text())
        digest=evidence['responses']['1']
        assert driver.sha(jar)==evidence['jar']
        for mode in ['single','standby']:
            dest=target/(mode+'.json')
            if dest.exists():continue
            prefix=uuid4().hex+':'
            with ExitStack() as stack:
                for port in [18384,18385]:
                    url=base.replace('18381',str(port))
                    args=['java','-Xms384m','-Xmx768m','-XX:ActiveProcessorCount=6','-jar',jar,'--server.address=127.0.0.1','--server.port='+str(port),'--management.server.port='+str(port+1000),'--spring.profiles.active=mysql','--spring.flyway.enabled=false','--spring.datasource.url=jdbc:mysql://127.0.0.1:23326/ec_pairs?sslMode=DISABLED&allowPublicKeyRetrieval=true&socketTimeout=10000','--spring.datasource.username=ec_pairs','--spring.datasource.password=perf-only-local','--spring.data.redis.host=127.0.0.1','--spring.data.redis.port=26399','--spring.data.redis.timeout=200ms','--spring.data.redis.connect-timeout=200ms','--lab.api.delay-ms=0','--pairs.prefix='+prefix]
                    proc=stack.enter_context(driver.process(args,mod+str(port)))
                    ready(url+'1',digest,proc)
                    if port==18384:primary=proc
                    start(url,3);finish()
                proxy=stack.enter_context(driver.process([driver.temp/'proxy',mode,'/'+path+'/'],'proxy'))
                assert ready(base+'1',digest,proxy)=='http://127.0.0.1:18384'
                start(base,9)
                time.sleep(3)
                elapsed=json.loads(driver.get(driver.control+'status'))['Elapsed']
                assert primary.poll()==None and 2.9<elapsed<4
                primary.terminate()
                report=finish()
                primary.wait(timeout=10)
                if mode=='standby':assert ready(base+'1',digest,proxy)=='http://127.0.0.1:18385'
                dest.write_text(json.dumps(dict(loadlab=report,signalTime=elapsed,sha256=evidence['jar'],mode=mode),indent=1,ensure_ascii=False))
                print(mod,mode,report['Codes'],flush=True)
