"""Produce isolated read-only experiment builds without touching any working service."""
import os,shutil,sys,subprocess,tempfile,hashlib
from pathlib import Path
here=Path(__file__).resolve().parent
root=here.parent.parent
stage=sys.argv[1]
temporary=tempfile.TemporaryDirectory(prefix='detail-')
work=Path(temporary.name)
shutil.copy(root/'pom.xml',work)
modules=['catalog','order','inventory']
for name in [s+'-service' for s in modules]+['api-baseline','detail-cache','monolith-baseline']:
    dest=work/name
    dest.mkdir()
    shutil.copy(root/name/'pom.xml',dest)
    if name!='monolith-baseline':shutil.copytree(root/name/'src',dest/'src')
for mod in modules:
    dest=work/(mod+'-service')
    package=dest/'src/main/java/lab/ecommerce'/mod
    if mod=='catalog':
        cfg=dest/'src/main/resources/application-mysql.yml'
        cfg.write_text(cfg.read_text().replace('    hikari:\n      maximum-pool-size: 20\n',''))
        jdbc=package/'infrastructure/JdbcCatalogRepository.java'
        s=jdbc.read_text()
        start=s.index('.query((row, index)',s.index('public Optional<Product> find('))
        jdbc.write_text(s[:start]+'.query(Product.class)'+s[s.index('.optional();',start):])
    api=package/'api'/(mod.title()+'Api.java')
    s=api.read_text().replace('orders.detail(id)','orders.find(id)').replace('inventory.detail(productId)','inventory.read(productId)')
    if mod=='catalog':s=s.replace('catalog.detail(id)','catalog.find(id)')
    if stage!='D0':
        from inject import install
        s=install(mod,stage,s,package)
    api.write_text(s)
mvn=shutil.which('mvn') or '/Applications/IntelliJ IDEA.app/Contents/plugins/maven-plugin/lib/maven3/bin/mvn'
subprocess.run([mvn,'-q','-o','-pl',','.join(m+'-service' for m in modules),'-am','package'],cwd=work,check=True)
for mod in modules:
    name=mod+'-service'
    out=Path(os.environ.get('DETAIL_BUILD_DIR', here/'.build'))/stage
    out.mkdir(exist_ok=True,parents=True)
    shutil.copy(work/name/'target'/(name+'.jar'),out)
    digest=hashlib.sha256()
    for folder in [work/name, work/'api-baseline', work/'detail-cache']:
        for f in sorted((folder/'src').rglob('*')):
            if f.is_file():digest.update(f.read_bytes())
    (out/(mod+'.sha256')).write_text(digest.hexdigest())
print(stage,'built')
