"""Same assertions against one disposable loopback-only MySQL 8.4 container and six isolated users."""
import os
import secrets
import subprocess
import time
from shop_runtime import SERVICES, run
from verify_shop import verify


def docker(*args, **kwargs):
    return subprocess.run(["docker", *args], check=True, text=True, stdout=subprocess.PIPE, **kwargs).stdout.strip()


if __name__=="__main__":
    env=dict(os.environ, MYSQL_ROOT_PASSWORD=secrets.token_hex(32))
    container=docker("run","--rm","-d","--pull=never","-e","MYSQL_ROOT_PASSWORD",
                     "--tmpfs","/var/lib/mysql","-p","127.0.0.1::3306","mysql:8.4",env=env)
    try:
        port=docker("port",container,"3306/tcp").split(":")[-1]
        password=secrets.token_hex(32)
        sql="".join(f"CREATE DATABASE ec_{s} CHARACTER SET utf8mb4;"
                    f"CREATE USER 'ec_{s}'@'%' IDENTIFIED BY '{password}';"
                    f"GRANT ALL ON `ec_{s}`.* TO 'ec_{s}'@'%';" for s in SERVICES)
        for _ in range(90):
            try:
                docker("exec",container,"sh","-c",'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -h127.0.0.1 -uroot -e "SELECT 1"',
                       stderr=subprocess.DEVNULL)
                break
            except subprocess.CalledProcessError:
                time.sleep(1)
        docker("exec","-i",container,"sh","-c",'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot',input=sql)
        with run(mysql_port=port, db_password=password) as shop:
            verify(shop)
    finally:
        docker("stop","--time","5",container)
