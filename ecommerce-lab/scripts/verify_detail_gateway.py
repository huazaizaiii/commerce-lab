"""Exercise the real HAProxy config against two disposable stand-in HTTP servers."""
from pathlib import Path
import subprocess
import tempfile
import time
import urllib.request
from uuid import uuid4

cfg = Path(__file__).resolve().parents[1] / 'deploy/detail-haproxy.cfg'
with tempfile.TemporaryDirectory() as folder:
    root = Path(folder)
    project = 'verify-gateway-' + uuid4().hex[:10]
    command = ['docker', 'compose', '-p', project, '-f', str(root/'compose.yaml')]
    services = f'''services:
  gateway:
    image: public.ecr.aws/docker/library/haproxy:3.0-alpine
    volumes:
      - "{cfg}:/usr/local/etc/haproxy/haproxy.cfg:ro"
    ports: ["127.0.0.1::8081", "127.0.0.1::8082", "127.0.0.1::8083"]
'''
    for role in ['primary', 'standby']:
        (root/f'{role}.conf').write_text(f'''server {{
          listen 8081;
          listen 8082;
          listen 8083;
          listen 9081;
          listen 9082;
          listen 9083;
          location = /actuator/health/readiness {{ return 200 "UP"; }}
          location / {{ return 200 "{role}"; }}
        }}''')
        services += f'''  {role}:
    image: public.ecr.aws/docker/library/nginx:alpine
    volumes:
      - "./{role}.conf:/etc/nginx/conf.d/default.conf:ro"
    networks:
      default:
        aliases: [catalog-{role}, order-{role}, inventory-{role}]
'''
    (root/'compose.yaml').write_text(services)

    def expect(role):
        deadline = time.monotonic() + 30
        while time.monotonic() < deadline:
            try:
                if all(urllib.request.urlopen(url, timeout=2).read().decode() == role for url in urls):
                    print('all routes PASS', role, flush=True)
                    return
            except OSError:
                pass
            time.sleep(.3)
        raise TimeoutError(role)

    try:
        subprocess.run(command + ['up', '-d'], check=True)
        urls = ['http://' + subprocess.check_output(command + ['port', 'gateway', str(port)],
                text=True).strip() for port in range(8081, 8084)]
        expect('primary')
        subprocess.run(command + ['stop', 'primary'], check=True)
        expect('standby')
        subprocess.run(command + ['start', 'primary'], check=True)
        expect('primary')
    finally:
        subprocess.run(command + ['down'], check=True)
