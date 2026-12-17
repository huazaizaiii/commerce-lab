"""Run against isolated in-memory databases using the three packaged Spring Boot apps."""
import json
import socket
import subprocess
import time
from pathlib import Path
from urllib.parse import urlencode
from urllib.request import Request, urlopen

root = Path(__file__).resolve().parents[1]
for module, route, state, payload in [
    ('catalog', 'products', '在售', dict(name='sample', priceCents=200)),
    ('order', 'orders', '待处理', dict(productName='sample', userId=1, quantity=1)),
    ('inventory', 'inventory', '充足', dict(warehouseCode='sample', quantity=9)),
]:
    for port in (18391, 19391):
        with socket.socket() as check:
            check.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            check.bind(('127.0.0.1', port))
    jar = root / f'{module}-service/target/{module}-service.jar'
    app = subprocess.Popen(['java', '-jar', jar, '--spring.profiles.active=h2',
        '--spring.datasource.url=jdbc:h2:mem:pagecheck;DB_CLOSE_DELAY=-1',
        '--server.port=18391', '--management.server.port=19391', '--lab.api.delay-ms=0'],
        stdout=subprocess.DEVNULL)
    def call(path, body=None):
        req = Request(f'http://127.0.0.1:18391/{route}'+path,
                      data=json.dumps(body).encode() if body else None,
                      headers={'Content-Type':'application/json'})
        with urlopen(req, timeout=5) as resp:
            return json.load(resp)
    try:
        for attempt in range(100):
            if app.poll() is not None:
                raise RuntimeError('JVM exited during startup')
            try:
                assert call('/count') == {'total':0}
                break
            except OSError:
                time.sleep(.3)
        else:
            raise TimeoutError(module)
        for i in range(1,4):
            call('', dict(payload,productId=i) if module!='catalog' else payload)
        condition = urlencode(dict(state=state,keyword='  SAMPLE  '))
        assert call('/count?'+condition)=={'total':3}
        assert call('/count?keyword=unmatched')=={'total':0}
        assert call('/count?state=unmatched')=={'total':0}
        first=call('/page?page=1&size=2&'+condition)
        last=call('/page?page=2&size=2&'+condition)
        assert set(first)=={'items','hasNext'} and len(first['items'])==2 and first['hasNext']
        assert len(last['items'])==1 and not last['hasNext']
        assert not call('/page?size=3')['hasNext']
        assert call('/page?size=2&page=3')=={'items':[], 'hasNext':False}
        print(route,'PASS',flush=True)
    finally:
        app.terminate()
        app.wait(timeout=15)
