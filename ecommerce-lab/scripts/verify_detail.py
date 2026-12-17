"""Verify packaged services with private H2 instances and a fresh, disposable Redis."""
import json
from pathlib import Path
import subprocess
import time
from urllib.request import Request, urlopen
from urllib.error import HTTPError
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier
from contextlib import contextmanager
from compare_learning_apis import compare_cache, compare_orders

root = Path(__file__).resolve().parents[1]

@contextmanager
def disposable_redis():
    container = subprocess.check_output(['docker', 'run', '-d', '--rm', '-p', '127.0.0.1::6379',
        'redis:7.4-alpine', '--save', '', '--appendonly', 'no'], text=True).strip()
    try:
        port = subprocess.check_output(['docker', 'port', container, '6379/tcp'], text=True)
        yield container, int(port.strip().split(':')[-1])
    finally:
        subprocess.run(['docker', 'stop', container], check=True)


def verify(container, redis_port, module, route, payload, field):
    jar = root / f'{module}-service/target/{module}-service.jar'
    app = subprocess.Popen(['java', '-jar', jar, '--spring.profiles.active=h2,detail',
        '--spring.datasource.url=jdbc:h2:mem:detailcheck;DB_CLOSE_DELAY=-1',
        '--server.port=18419', '--management.server.port=19419', '--lab.api.delay-ms=0',
        '--spring.data.redis.host=127.0.0.1', f'--spring.data.redis.port={redis_port}',
        '--logging.level.root=WARN'])

    def call(path, method='GET', body=None, status=None, headers=None):
        req = Request(f'http://127.0.0.1:18419/{route}'+path, method=method,
                      data=json.dumps(body).encode() if body else None,
                      headers={'Content-Type':'application/json', **(headers or {})})
        try:
            with urlopen(req, timeout=5) as resp:
                assert status is None or resp.status == status
                return json.loads(resp.read() or 'null')
        except HTTPError as error:
            if error.code != status:
                raise AssertionError((error.code, error.read())) from error

    def metrics():
        return urlopen('http://127.0.0.1:19419/actuator/prometheus', timeout=5).read().decode()

    try:
        for attempt in range(100):
            if app.poll() is not None:
                raise RuntimeError('JVM exited during startup')
            try:
                if urlopen('http://127.0.0.1:19419/actuator/health/readiness').status == 200:
                    break
            except OSError:
                time.sleep(.3)
        else:
            raise TimeoutError(module)
        for attempt in range(30):
            call('/90000000', status=404)
            if 'event="bloom"' in metrics():
                break
            time.sleep(.2)
        else:
            raise AssertionError('Bloom not ready')
        call('/1', status=404)
        call('', 'POST', payload)
        barrier = Barrier(12, timeout=5)

        def simultaneous_read(_):
            barrier.wait()
            return call('/1')[field]

        def database_reads():
            return sum(float(line.split()[-1]) for line in metrics().splitlines()
                       if line.startswith('lab_detail_events_total') and 'event="database"' in line)

        before = database_reads()
        with ThreadPoolExecutor(max_workers=12) as pool:
            assert list(pool.map(simultaneous_read, range(12))) == [payload[field]] * 12
        assert database_reads() - before == 1
        table = {'catalog':'products', 'inventory':'stock', 'order':'orders'}[module]
        ttl = int(subprocess.check_output(['docker', 'exec', container, 'redis-cli', 'TTL',
                                          f'commerce:v3:{table}:1']))
        assert 88 <= ttl <= 150, ttl
        assert call('/1')[field] == payload[field]
        time.sleep(2.2)
        assert call('/1')[field] == payload[field]
        change = dict(payload, **{field: 12})
        if module == 'inventory':
            change['expectedQuantity'] = 9
            change['expectedVersion'] = call('/1')['version']
        call('/1', 'PUT', change)
        assert call('/1')[field] == 12
        if module == 'inventory':
            for _ in range(2):
                call('/1/deductions', 'POST', {'quantity':2}, headers={'Idempotency-Key':'f6925a0d-788c-402f-a083-67971bbe4bb9'})
            assert call('/1')['quantity'] == 10
        call('/1', 'DELETE')
        call('/1', status=404)
        call('/1', status=404)
        events = [line for line in metrics().splitlines() if line.startswith('lab_detail_events_total')]
        for name in ('database', 'local', 'redis', 'negative', 'bloom'):
            assert f'event="{name}"' in str(events), events
        assert 'redis_error' not in str(events), events
        # Keep the data in Redis while simulating a temporary outage.
        call('', 'POST', dict(payload, productId=2) if module == 'inventory' else payload)
        assert call('/2')[field] == payload[field]
        subprocess.run(['docker', 'pause', container], check=True)
        try:
            before = database_reads()
            call('/12345', status=404)
            assert database_reads() > before and 'event="redis_error"' in metrics()
            call('/2', 'DELETE')
            call('/2', status=404)
            assert urlopen('http://127.0.0.1:19419/actuator/health/readiness', timeout=5).status == 200
        finally:
            subprocess.run(['docker', 'unpause', container], check=True)
        for _ in range(20):
            time.sleep(.3)
            if int(subprocess.check_output(['docker','exec',container,'redis-cli','EXISTS',
                                           f'commerce:v3:{table}:2'])) == 0:
                break
        else:
            raise AssertionError('pending invalidation not applied')
        # A timed-out Redis command may execute before the durable outbox is acknowledged.
        # Check that normal cache reads actually resume before measuring source counts.
        for _ in range(30):
            call('/2', status=404)
            if int(subprocess.check_output(['docker', 'exec', container, 'redis-cli', 'EXISTS',
                                           f'commerce:v3:{table}:2'])) == 1:
                call('/2', status=404)
                break
            time.sleep(.25)
        else:
            raise AssertionError('negative cache did not recover')
        if module == 'catalog':
            compare_cache(18419, 5)
        if module == 'order':
            compare_orders(18419, 10)
        print(route, 'PASS, 12 concurrent reads -> 1 DB read, TTL', ttl, 'outage and recovery PASS', flush=True)
    finally:
        app.terminate()
        app.wait(timeout=15)


for module, route, payload, field in [
    ('catalog', 'products', dict(name='sample', priceCents=200), 'priceCents'),
    ('order', 'orders', dict(productName='sample', productId=1, userId=1, quantity=1), 'quantity'),
    ('inventory', 'inventory', dict(productId=1, warehouseCode='sample', quantity=9), 'quantity'),
]:
    with disposable_redis() as (container, port):
        verify(container, port, module, route, payload, field)
