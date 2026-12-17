import os,sys,json,shutil,tempfile,hashlib,subprocess as sp,time,socket
from pathlib import Path
from urllib.request import urlopen,Request
from urllib.error import HTTPError
from contextlib import contextmanager
from uuid import uuid4
root=Path(__file__).resolve().parent
os.chdir(root)
lab=Path(os.getenv('LOADLAB_SRC','../../../loadlab-api')).resolve()
build=root/'.build'
temp=Path(tempfile.mkdtemp(prefix='pairs-lab-'))
for src in [*lab.glob('*.go'),lab/'go.mod']:shutil.copy(src,temp)
main=(temp/'main.go')
main.write_text(main.read_text().replace('127.0.0.1:879','127.0.0.1:1879'))
sp.run(['go','build','-o','lab','.'],cwd=temp,check=True)
def sha(p):return hashlib.sha256(p.read_bytes()).hexdigest()
def get(url,data=None):
    for i in range(4):
        try:
            req=Request(url,None if data is None else json.dumps(data).encode(),{'X-Loadlab':'1','Content-Type':'application/json'})
            with urlopen(req,timeout=4) as r:return r.read()
        except HTTPError:raise
        except OSError:
            if data is not None or i==3:raise
            time.sleep(.2)
def metrics():
    values={}
    for line in get('http://127.0.0.1:19381/actuator/prometheus').decode().splitlines():
        if not line or line.startswith('#'):continue
        k=line.split('{')[0]
        if k.startswith('pairs_') or k in ['hikaricp_connections_max','jvm_gc_pause_seconds_sum']:
            values[k]=float(line.split()[-1]) if line.split()[-1]!='NaN' else None
        if 'uri="/'+path+'/{' in line and 'method="GET"' in line:
            for name in ['sql','acquire','http']:
                if (name=='http' and k.startswith('http_server_requests_seconds_')) or (k.startswith('commerce_stage_seconds_') and 'stage="'+name+'"' in line):
                    if k.endswith(('_sum','_count')):
                        key=name+'_'+k.split('_')[-1]
                        values[key]=values.get(key,0)+float(line.split()[-1])
    return values
def run(label,c,seconds,start=1,limit=0,rate=0,target='{{id}}'):
    cfg=dict(Workers=c,Target=base+target,Method='GET',Seconds=seconds,Rate=rate,Timeout=3000,Range=1000,Limit=limit,Start=start)
    a=metrics()
    get(control+'start',cfg)
    while True:
        time.sleep(.18)
        r=json.loads(get(control+'status'))
        if r['State']=='done':break
        assert r['State']=='running'
    b=metrics()
    assert not r['Active'] and r['Config']['Target']==cfg['Target'] and r['Count']>0
    row=dict(label=label,loadlab=r,before=a,after=b)
    (out/(label+'.json')).write_text(json.dumps(row,ensure_ascii=False,indent=1))
    print(mod,stage,label,round(r['Success']/r['Elapsed']),r['P95'],r['Codes'],'sql',int(b.get('sql_count',0)-a.get('sql_count',0)),flush=True)
    return r
def hot():
    run('warm',64,4)
    rows=[run('hot'+str(c),c,3) for c in [1,8,16,32,64,128,256,512]]
    top=max([r for r in rows if r['Success']>=.999*r['Count']],key=lambda r:r['Success']/r['Elapsed'])
    for i in [1,2]:run('confirm'+str(i),top['Config']['Workers'],4)
@contextmanager
def process(args,name,env=None):
    with (temp/(name+'.log')).open('w') as f:
        p=sp.Popen(args,stdout=f,stderr=sp.STDOUT,env=env)
        try:yield p
        finally:
            p.terminate()
            try:p.wait(10)
            except sp.TimeoutExpired:p.kill();p.wait()
def check():
    hashes={}
    for n in [1,42,1000,1000000]:
        body=get(base+str(n))
        assert json.loads(body)['productId' if mod=='inventory' else 'id']==n
        hashes[n]=hashlib.sha256(body).hexdigest()
    try:get(base+'9999999')
    except HTTPError as e:assert e.code==404
    else:raise ValueError('expected 404')
    return hashes
control='http://127.0.0.1:18790/api/'
print(temp,flush=True)
for port in (18381,19381,18790,18791):
    with socket.socket() as sock:sock.setsockopt(socket.SOL_SOCKET,socket.SO_REUSEADDR,1);sock.bind(('127.0.0.1',port))
if __name__=='__main__':
 with process([temp/'lab'],'go',dict(os.environ,LOADLAB_PORTS='18381',GOMAXPROCS='4')) as engine:
  for stage in sys.argv[1:]:
   for mod,path in [('catalog','products'),('order','orders'),('inventory','inventory')]:
     if mod not in os.getenv('ONLY','catalog order inventory').split():continue
     base='http://127.0.0.1:18381/'+path+'/'
     jar=build/stage/(mod+'-service.jar')
     out=Path('../../'+mod+'-service/performance-test/pairs')/stage
     if (out/'passed.txt').exists():continue
     out.mkdir(parents=True,exist_ok=True)
     prefix=uuid4().hex+':'
     args=['java','-Xms512m','-Xmx768m','-XX:ActiveProcessorCount=6','-jar',jar,'--server.address=127.0.0.1','--server.port=18381','--management.server.port=19381','--spring.profiles.active=mysql','--spring.flyway.enabled=false','--spring.datasource.url=jdbc:mysql://127.0.0.1:23326/ec_pairs?sslMode=DISABLED&allowPublicKeyRetrieval=true&socketTimeout=10000','--spring.datasource.username=ec_pairs','--spring.datasource.password=perf-only-local','--spring.data.redis.host=127.0.0.1','--spring.data.redis.port=26399','--spring.data.redis.timeout=200ms','--spring.data.redis.connect-timeout=200ms','--lab.api.delay-ms=0','--pairs.prefix='+prefix]
     with process(args,mod) as app:
         for i in range(80):
             if app.poll()!=None:raise RuntimeError((temp/(mod+'.log')).read_text()[-1800:])
             try:get(base+'1');break
             except OSError:time.sleep(.5)
         initial=check()
         if stage!='D0':assert initial=={int(k):v for k,v in json.loads((out.parent/'D0'/'passed.txt').read_text())['responses'].items()}
         if stage=='D0':hot()
         else:
             import scenarios
             scenarios.test(stage,run,hot,prefix)
         assert initial==check()
         (out/'passed.txt').write_text(json.dumps(dict(responses=initial,jar=sha(jar),sources=(build/stage/(mod+'.sha256')).read_text(),engine={p.name:sha(p) for p in temp.glob('*.go')}),indent=2))
