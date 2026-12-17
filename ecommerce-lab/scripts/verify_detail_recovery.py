"""Run two catalog JVMs against disposable MySQL and Redis. No daily databases are used."""
from contextlib import contextmanager
from pathlib import Path
from urllib.request import Request, urlopen
import json
import secrets
import socket
import subprocess
import time

ROOT = Path(__file__).resolve().parents[1]
JAR = ROOT / 'catalog-service/target/catalog-service.jar'


def docker(*args):
    return subprocess.check_output(['docker', *args], text=True).strip()


@contextmanager
def container(image, port, *args):
    name = docker('run', '--rm', '-d', '-p', f'127.0.0.1::{port}', *args, image)
    try:
        mapped = int(docker('port', name, f'{port}/tcp').split(':')[-1])
        yield name, mapped
    finally:
        docker('stop', name)


def wait_for(check, timeout=30):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        try:
            if check():
                return
        except OSError:
            pass
        time.sleep(.15)
    raise TimeoutError(check)


def free_port():
    with socket.socket() as sock:
        sock.bind(('127.0.0.1', 0))
        return sock.getsockname()[1]


@contextmanager
def application(mysql, redis, password):
    port, management = free_port(), free_port()
    process = subprocess.Popen(['java', '-Xmx256m', '-jar', JAR,
        '--spring.profiles.active=mysql,detail', '--spring.datasource.username=lab',
        '--spring.datasource.password=' + password,
        f'--spring.datasource.url=jdbc:mysql://127.0.0.1:{mysql}/lab?sslMode=DISABLED&allowPublicKeyRetrieval=true',
        '--spring.data.redis.host=127.0.0.1', f'--spring.data.redis.port={redis}',
        f'--server.port={port}', f'--management.server.port={management}',
        '--lab.detail.local-ttl-ms=30000', '--lab.api.delay-ms=0', '--logging.level.root=ERROR'])

    def ready():
        if process.poll() is not None:
            raise RuntimeError('JVM exited')
        with urlopen(f'http://127.0.0.1:{management}/actuator/health/readiness', timeout=2) as resp:
            return resp.status == 200

    def request(path, method='GET', price=None):
        data = None if price is None else json.dumps(dict(name='probe', priceCents=price)).encode()
        req = Request(f'http://127.0.0.1:{port}/products{path}', data, method=method,
                      headers={'Content-Type': 'application/json'})
        with urlopen(req, timeout=5) as resp:
            return json.load(resp)['priceCents']

    try:
        wait_for(ready, 60)
        yield request
    finally:
        process.terminate()
        process.wait(timeout=20)


def verify():
    password = secrets.token_hex(16)
    with container('mysql:8.4', 3306, '-e', 'MYSQL_RANDOM_ROOT_PASSWORD=yes',
                   '-e', 'MYSQL_DATABASE=lab', '-e', 'MYSQL_USER=lab',
                   '-e', 'MYSQL_PASSWORD=' + password) as (db, mysql), \
            container('redis:7.4-alpine', 6379) as (cache, redis):

        def sql(statement):
            return docker('exec', '-e', 'MYSQL_PWD=' + password, db, 'mysql', '-ulab',
                          '-h127.0.0.1', '-N', 'lab', '-e', statement)

        def online():
            try:
                return sql('SELECT 1') == '1'
            except subprocess.CalledProcessError:
                return False

        def outstanding():
            return int(sql('SELECT COUNT(*) FROM detail_outbox'))

        wait_for(online, 90)
        with application(mysql, redis, password) as writer:
            assert writer('', 'POST', 100) == 100
            assert writer('/1') == 100
            with application(mysql, redis, password) as reader:
                assert reader('/1') == 100
                assert reader('/1') == 100
                assert writer('/1', 'PUT', 120) == 120
                wait_for(lambda: reader('/1') == 120, 4)
                print('PASS cross-instance eviction before 30s L1 expiry', flush=True)
            assert writer('/1') == 120
            key = 'commerce:v3:products:1'
            old = docker('exec', cache, 'redis-cli', '--raw', 'GET', key)
            assert json.loads(old)['priceCents'] == 120
            docker('pause', cache)
            try:
                assert writer('/1', 'PUT', 130) == 130
                assert outstanding() == 1
                assert writer('/1') == 130
            except BaseException:
                docker('unpause', cache)
                raise

        docker('unpause', cache)
        assert outstanding() == 1
        # Timed-out commands can still run after unpausing. Restore the previous snapshot
        # explicitly to make a lost invalidation deterministic.
        docker('exec', cache, 'redis-cli', 'SET', key, old, 'EX', '120')
        assert docker('exec', cache, 'redis-cli', '--raw', 'GET', key) == old
        with application(mysql, redis, password) as restarted:
            assert restarted('/1') == 130
            wait_for(lambda: outstanding() == 0)
            assert restarted('/1') == 130
            print('PASS stale Redis entry repaired from MySQL outbox after JVM restart', flush=True)


if __name__ == '__main__':
    verify()
