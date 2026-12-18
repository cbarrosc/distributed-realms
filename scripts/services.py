"""Control de procesos Java locales desde la raíz del laboratorio (Linux)."""
import fcntl
import json
import os
from pathlib import Path
import re
import select
import shutil
import signal
import socket
import subprocess
import sys
import time
from urllib.error import URLError
from urllib.request import urlopen
from uuid import uuid4

PORTS = {"quest": 8080, "hero": 8081, "inventory": 8082}
LOGS = Path(".lab/logs")
PIDS = Path(".lab/pids")


def listening(port):
    try:
        with socket.create_connection(("127.0.0.1", port), timeout=.5):
            return True
    except OSError:
        return False


def health(port, path, status):
    try:
        with urlopen(f"http://127.0.0.1:{port}/{path}", timeout=2) as response:
            return json.load(response)["status"] == status
    except (URLError, OSError, ValueError, KeyError):
        return False


def infra():
    return health(4566, "_localstack/health", "UP") and health(4500, "api/health", "ok")


def wait(check, message, timeout=60):
    deadline = time.monotonic() + timeout
    while not check():
        if time.monotonic() >= deadline:
            raise SystemExit(message)
        time.sleep(.25)


def pid(name):
    # A PID may be recycled. Only operate on a JVM with our unique launch token.
    path = PIDS / name
    if not path.exists():
        return None
    number, token = path.read_text().split()
    try:
        args = Path(f"/proc/{int(number)}/cmdline").read_bytes().split(b"\0")
    except (FileNotFoundError, ProcessLookupError, PermissionError):
        return None
    return int(number) if f"-Drealms.run={token}".encode() in args else None


def stop(name, force=False):
    number = pid(name)
    if not number:
        return
    try:
        fd = os.pidfd_open(number)
        try:
            if pid(name) != number:
                return
            signal.pidfd_send_signal(fd, signal.SIGKILL if force else signal.SIGTERM)
            if not select.select([fd], [], [], 20)[0]:
                raise SystemExit(f"{name} sigue activo. Revisa los logs.")
        finally:
            os.close(fd)
    except ProcessLookupError:
        pass
    (PIDS / name).unlink(missing_ok=True)
    print(f"{name} detenido")


def start(name, pause):
    if pid(name):
        print(f"{name} ya activo")
        return
    port = PORTS[name]
    if listening(port):
        raise SystemExit(f"Puerto {port} ocupado por otro proceso")
    jar = Path(f"{name}/target/{name}-1.jar")
    if not jar.exists():
        raise SystemExit("Ejecuta task build primero")
    token = uuid4().hex
    log = LOGS / name
    with log.open("ab") as output:
        offset = output.tell()
        proc = subprocess.Popen(["java", f"-Drealms.run={token}", "-jar", str(jar)],
                                env={**os.environ, "PAUSE_REWARD": pause if name == "hero" else ""},
                                stdin=subprocess.DEVNULL, stdout=output, stderr=subprocess.STDOUT,
                                start_new_session=True)
    (PIDS / name).write_text(f"{proc.pid} {token}")

    def ready():
        if proc.poll() is not None:
            raise SystemExit(f"Falló {name}. Revisa {log}")
        with log.open("rb") as stream:
            stream.seek(offset)
            return f"Started {name.title()}".encode() in stream.read() and listening(port)

    try:
        wait(ready, f"Tiempo agotado. Revisa {log}")
    except (SystemExit, KeyboardInterrupt):
        stop(name)
        raise
    print(f"{name} activo en {port} (PID {proc.pid})")


def doctor():
    checks = {
        "Java 25": shutil.which("java") and re.search(r'version "25[."]', subprocess.getoutput("java -version")),
        "Maven Wrapper": os.access("mvnw", os.X_OK),
        "Python 3.9+ y Linux con pidfd": sys.version_info >= (3, 9) and hasattr(os, "pidfd_open"),
        "Docker": shutil.which("docker") and subprocess.call(["docker", "info"], stdout=subprocess.DEVNULL) == 0,
        "Compose": shutil.which("docker") and subprocess.call(["docker", "compose", "config", "-q"]) == 0,
    }
    for port, path, status in [(4566, "_localstack/health", "UP"), (4500, "api/health", "ok")]:
        checks[f"Puerto {port} libre o disponible"] = not listening(port) or health(port, path, status)
    for name, port in PORTS.items():
        checks[f"Puerto {port} libre o gestionado"] = pid(name) or not listening(port)
    for label, ok in checks.items():
        print("OK" if ok else "FALTA", label)
    if not all(checks.values()):
        raise SystemExit(1)


def main(action, target="all", pause=""):
    if action == "doctor":
        return doctor()
    if action == "health":
        wait(infra, "Floci o su consola no responden")
        return print("Floci y UI disponibles")
    if action == "status":
        print("Floci", health(4566, "_localstack/health", "UP"), "UI", health(4500, "api/health", "ok"))
        for name, port in PORTS.items():
            print(name, port, "PID", pid(name) or "-", "conectado" if listening(port) else "sin conexión")
        return
    if action == "manual":
        if not re.fullmatch(r"[a-zA-Z0-9_-]{1,100}", pause):
            raise SystemExit("REWARD inválido")
        stop("hero")
        action = "up"
    if action == "experiment":
        if any(pid(name) or listening(port) for name, port in PORTS.items()):
            raise SystemExit("Ejecuta task services:stop antes del ensayo aislado")
        sys.exit(subprocess.call([sys.executable, "scripts/lab.py"]))
    for name in PORTS if target == "all" else [target]:
        if action in ("stop", "kill", "restart"):
            stop(name, action == "kill")
        if action in ("up", "restart"):
            start(name, pause)


if __name__ == "__main__":
    for directory in (LOGS, PIDS):
        directory.mkdir(parents=True, exist_ok=True)
    with Path(".lab/control.lock").open("w") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        main(*sys.argv[1:])
