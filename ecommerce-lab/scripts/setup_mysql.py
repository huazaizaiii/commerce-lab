"""Create local app schemas and database-scoped accounts on the lab MySQL container."""
from pathlib import Path
import os
import re
import secrets
import subprocess

root = Path(__file__).resolve().parents[1]
os.chdir(root)
env = root / ".env"
settings = dict(line.split("=", 1) for line in env.read_text().splitlines()
                if "=" in line and not line.startswith("#")) if env.exists() else {}

def ensure_secret(key):
    if key not in settings:
        settings[key] = secrets.token_hex(24)
        with os.fdopen(os.open(env, os.O_CREAT | os.O_APPEND | os.O_WRONLY, 0o600), "a") as out:
            out.write(f"\n{key}={settings[key]}\n")
    password = settings[key]
    if not re.fullmatch(r"[a-zA-Z0-9_-]{24,128}", password):
        raise ValueError(f"Invalid local password format for {key}")
    return password


for name in ("COMMERCE_ADMIN_KEY", "COMMERCE_SERVICE_KEY"):
    if len(ensure_secret(name)) < 32:
        raise ValueError(f"Use at least 32 characters for {name}")
if settings["COMMERCE_ADMIN_KEY"] == settings["COMMERCE_SERVICE_KEY"]:
    raise ValueError("Admin and service keys must differ")

statements = []
for service in ("catalog", "order", "inventory", "customer", "payment", "fulfillment"):
    password = ensure_secret(f"EC_{service.upper()}_PASSWORD")
    db = f"ec_{service}"
    statements.extend([
        f"CREATE DATABASE IF NOT EXISTS `{db}` CHARACTER SET utf8mb4;",
        f"CREATE USER IF NOT EXISTS '{db}'@'%' IDENTIFIED BY '{password}';",
        f"GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES, DROP ON `ec\\_{service}`.* TO '{db}'@'%';",
    ])

subprocess.run(["docker", "compose", "-f", "compose.lab.yaml", "exec", "-T", "inventory-mysql",
                "sh", "-c", 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot'],
               input="\n".join(statements), text=True, check=True)
