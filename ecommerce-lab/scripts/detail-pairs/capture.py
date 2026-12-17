"""Replay completed LoadLab JSON through the original LoadLab React UI for screenshots."""
import tempfile, shutil, subprocess, os, json,sys
from pathlib import Path
from report import images, services
web=Path(os.environ.get('LOADLAB_WEB','../../../loadlab-web')).resolve()
chrome=os.environ.get('CHROME','/Applications/Google Chrome.app/Contents/MacOS/Google Chrome')
with tempfile.TemporaryDirectory() as root:
    root=Path(root)
    for source in web.iterdir():
        if source.suffix in ('.html','.jsx','.css','.js','.json'):shutil.copy(source,root)
    (root/'node_modules').symlink_to(web/'node_modules',target_is_directory=True)
    presets=root/'presets.js'
    presets.write_text(presets.read_text().replace('8081/products','18381/products').replace('8082/orders','18381/orders').replace('8083/inventory','18381/inventory'))
    p=root/'src.jsx'
    s=p.read_text()
    start=s.index('  useEffect(() => {',s.index('function App()'))
    stop=s.index('  async function submit',start)
    s=s[:start]+'''  useEffect(() => {
      show(window.replay);
      set(window.replay.Config);
      connect(true);
    }, []);
'''+s[stop:]
    s=s.replace('"引擎在线"','"实测回放 · "+window.replay.version').replace('<form onSubmit={submit}>','<form onSubmit={e=>e.preventDefault()}>')
    p.write_text(s)
    subprocess.run([web/'node_modules/.bin/vite','build','--base','./'],cwd=root,check=True)
    dist=root/'dist'
    js=next((dist/'assets').glob('*.js')).read_text()
    css=next((dist/'assets').glob('*.css')).read_text()
    for folder,v,path in images(sys.argv[1:] or services):
        data=json.loads(path.read_text())['loadlab']
        data['version']=v
        html=dist/'read.html'
        html.write_text('<meta charset="UTF-8"><style>'+css+'</style><body style="margin:0"><div id="root"></div><script>window.replay='+json.dumps(data).replace('<',r'\u003c')+'</script><script type="module">'+js.replace('</script>',r'<\/script>')+'</script>')
        target=(folder/'screenshots'/(v+'.png')).resolve()
        target.parent.mkdir(exist_ok=True)
        if target.exists() and target.stat().st_mtime>path.stat().st_mtime:continue
        subprocess.run([chrome,'--headless','--disable-background-networking','--no-first-run','--disable-extensions','--user-data-dir='+str(root/'profile'),'--window-size=1390,990','--virtual-time-budget=2000','--hide-scrollbars','--screenshot='+str(target),html.as_uri()],check=True,stderr=subprocess.DEVNULL)
        assert target.stat().st_size>45000
