"""Run the shop against six disposable H2 or MySQL databases. Never uses the project's .env or existing schemas."""
from contextlib import contextmanager
from pathlib import Path
from tempfile import TemporaryDirectory
from urllib.request import Request, urlopen
from urllib.error import HTTPError
import json
import os
import secrets
import socket
import subprocess
import time

ROOT = Path(__file__).resolve().parents[1]
SERVICES = ("catalog", "order", "inventory", "customer", "payment", "fulfillment")


def free_ports():
    sockets = []
    try:
        for _ in SERVICES:
            sock = socket.socket()
            sock.bind(("127.0.0.1", 0))
            sockets.append(sock)
        return [s.getsockname()[1] for s in sockets]
    finally:
        for sock in sockets:
            sock.close()


class Shop:
    def __init__(self, directory, demo, mysql_port=None, db_password=None):
        self.mysql = mysql_port is not None
        ports = free_ports()
        self.urls = dict(zip(SERVICES, [f"http://127.0.0.1:{port}" for port in ports]))
        self.directory = Path(directory)
        self.processes = {}
        self.admin = secrets.token_hex(32)
        self.internal = secrets.token_hex(32)
        self.env = {**os.environ, **{f"COMMERCE_{key.upper()}_URL": url for key, url in self.urls.items()},
                    "COMMERCE_ADMIN_KEY": self.admin, "COMMERCE_SERVICE_KEY": self.internal,
                    "COMMERCE_MOCK_ENABLED": "true", "COMMERCE_RECOVERY_MS": "500",
                    "COMMERCE_PAYMENT_TTL_SECONDS": "900" if demo else "12"}

        if self.mysql:
            self.env.update(MYSQL_HOST="127.0.0.1",MYSQL_PORT=mysql_port)
            self.env.update({f"EC_{service.upper()}_PASSWORD": db_password for service in SERVICES})

    def start(self, name):
        jar = ROOT / f"{name}-service/target/{name}-service.jar"
        if not jar.exists():
            raise RuntimeError(f"Build the Maven project first: {jar}")
        with (self.directory / (name+".log")).open("ab") as log:
            self.processes[name] = subprocess.Popen([
                "java", "-Xmx240m", "-XX:ActiveProcessorCount=2", "-jar", str(jar),
                "--server.address=127.0.0.1",
                *(["--spring.profiles.active=mysql"] if self.mysql else
                  ["--spring.profiles.active=h2","--spring.datasource.url=jdbc:h2:file:./"+name]),
                "--server.port="+self.urls[name].split(":")[-1], "--management.server.port=-1",
                "--lab.api.delay-ms=0"], cwd=self.directory, env=self.env, stdout=log, stderr=log)

    def ready(self, name):
        deadline = time.monotonic()+90
        while time.monotonic()<deadline and self.processes[name].poll() is None:
            try:
                with urlopen(self.urls[name]+"/v3/api-docs", timeout=4) as response:
                    if "/v2/" in response.read().decode():
                        return
            except (OSError, HTTPError):
                time.sleep(.3)
        raise RuntimeError(name+" startup failed")

    def stop(self, name):
        p = self.processes.pop(name)
        if p.poll() is None:
            p.terminate()
            try:
                p.wait(timeout=12)
            except subprocess.TimeoutExpired:
                p.kill()
                p.wait()

    def call(self, service, path, data=None, *, token=None, admin=False, internal=False, key=None,
             method=None, expected=(200, 201, 204)):
        headers = {"Content-Type": "application/json"}
        if token:
            headers["Authorization"] = "Bearer "+token
        if admin:
            headers["X-Admin-Key"] = self.admin
        if internal:
            headers["X-Service-Key"] = self.internal
        if key:
            headers["Idempotency-Key"] = key
        req = Request(self.urls[service]+"/v2/"+path, headers=headers, method=method,
                      data=None if data is None else json.dumps(data).encode())
        try:
            result = urlopen(req, timeout=15)
        except HTTPError as error:
            result = error
        with result:
            content = result.read()
            assert result.status in expected, (service, path, result.status, content[:500])
            return json.loads(content) if content else None


@contextmanager
def run(demo=False, mysql_port=None, db_password=None):
    with TemporaryDirectory(prefix="commerce-h2-") as directory:
        shop = Shop(directory,demo,mysql_port,db_password)
        try:
            for service in SERVICES:
                shop.start(service)
            for service in SERVICES:
                shop.ready(service)
            yield shop
        except Exception:
            for name in SERVICES:
                log = Path(directory)/(name+".log")
                if log.exists():
                    lines=log.read_text().splitlines()
                    errors=[i for i, line in enumerate(lines) if "ERROR" in line or "Caused by:" in line]
                    if errors:
                        print(name, *lines[errors[-1]:errors[-1]+14], sep=chr(10))
                    elif name in shop.processes and shop.processes[name].poll() is not None:
                        print(name,*lines[-10:],sep=chr(10))
            raise
        finally:
            for proc in shop.processes.values():
                if proc.poll() is None:
                    proc.terminate()
            for name in list(shop.processes):
                shop.stop(name)
