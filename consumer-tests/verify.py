"""Temporary TLS endpoint and black-box checks for the two standalone consumers."""
import argparse
from collections import Counter
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import re
import secrets
import ssl
import subprocess
import threading
import time
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parent.parent
TILE = (ROOT / "sample/fixtures/A/0/0/0.png").read_bytes()


def prepare(base):
    from cryptography import x509
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.x509.oid import NameOID
    base.mkdir()
    (base / "res/raw").mkdir(parents=True)
    (base / "res/xml").mkdir()
    manifest = (ROOT / "consumer-tests/AndroidManifest.xml").read_text(encoding="utf8")
    manifest = manifest.replace("@internet", '<uses-permission android:name="android.permission.INTERNET" />')
    (base / "AndroidManifest.xml").write_text(manifest.replace(
        "<application ", '<application android:networkSecurityConfig="@xml/lab_config" '), encoding="utf8")
    (base / "res/xml/lab_config.xml").write_text(
        '<network-security-config><domain-config><domain includeSubdomains="false">localhost</domain>'
        '<trust-anchors><certificates src="@raw/lab"/></trust-anchors>'
        '</domain-config></network-security-config>', encoding="utf8")
    key = ec.generate_private_key(ec.SECP256R1())
    name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "localhost")])
    now = datetime.now(timezone.utc)
    cert = (x509.CertificateBuilder().subject_name(name).issuer_name(name).public_key(key.public_key())
            .serial_number(x509.random_serial_number()).not_valid_before(now - timedelta(minutes=15))
            .not_valid_after(now + timedelta(hours=6))
            .add_extension(x509.SubjectAlternativeName([x509.DNSName("localhost")]), critical=False)
            .sign(key, hashes.SHA256()))
    (base / "res/raw/lab.crt").write_bytes(cert.public_bytes(serialization.Encoding.PEM))
    (base / "tls.key").write_bytes(key.private_bytes(serialization.Encoding.PEM,
        serialization.PrivateFormat.PKCS8, serialization.NoEncryption()))


def probe(adb, package, base, keep_alive, http10):
    run = str(secrets.randbelow(2_000_000_000) + 1)
    counts, errors = Counter(), []
    started = threading.Barrier(3, timeout=8)
    entered, cancelled = threading.Event(), threading.Event()
    lock = threading.Lock()

    class Handler(BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.0" if http10 else "HTTP/1.1"

        def log_message(self, *args):
            pass

        def do_GET(self):
            match = re.fullmatch("/" + run + r"/(?:(a|b|slow)/0/0/0\.png|(app|entered))", self.path)
            if not match:
                errors.append("unknown path")
                return self.send_error(404)
            name = match[1] or match[2]
            if self.headers.get("X-App-Probe") != ("app" if match[2] else None):
                errors.append("interceptor " + name)
            if match[1]:
                agent = "TileConsumer/1.0" if name == "b" else package + " (TileMap)"
                if self.headers.get("User-Agent") != agent:
                    errors.append("identity " + name)
            with lock:
                counts[name] += 1
                attempt = counts[name]
            if name == "b" and attempt > 1:
                close = self.headers.get("Connection", "").lower() == "close"
                if close != (http10 and not keep_alive):
                    errors.append("unexpected connection policy")
            if name in ("a", "b", "app") and attempt == 1:
                try:
                    started.wait()
                except threading.BrokenBarrierError:
                    errors.append("no overlap " + name)
            if name == "slow":
                entered.set()
                self.connection.settimeout(8)
                try:
                    if not self.connection.recv(1):
                        cancelled.set()
                except (ConnectionResetError, ssl.SSLEOFError):
                    cancelled.set()
                except TimeoutError:
                    errors.append("slow request not cancelled")
                return
            status = 503 if name == "b" and attempt == 1 else 200
            data = TILE if status == 200 else b"busy"
            if name == "app":
                data = b"ok"
            elif name == "entered":
                data = b"yes" if entered.is_set() else b"no"
            self.send_response(status)
            if http10 and keep_alive:
                self.send_header("Connection", "keep-alive")
            elif not http10 and not keep_alive:
                self.send_header("Connection", "close")
            self.send_header("Cache-Control", "max-age=3600" if name == "a" else "no-store")
            self.send_header("Content-Type", "image/png" if data is TILE else "text/plain")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)
            if http10 and not keep_alive:
                self.close_connection = True

    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(base / "res/raw/lab.crt", base / "tls.key")
    with ThreadingHTTPServer(("127.0.0.1", 0), Handler) as server:
        server.socket = context.wrap_socket(server.socket, server_side=True)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        port = str(server.server_port)
        adb("reverse", "--no-rebind", "tcp:" + port, "tcp:" + port)
        try:
            launch(adb, package, "--ei", "testPort", port, "--ei", "testRun", run)
            deadline = time.monotonic() + 65
            steps = []
            while time.monotonic() < deadline:
                log = adb("logcat", "-d", "-v", "raw", "-s", "TileConsumer:I")
                steps = [line.split("|", 1)[1] for line in log.splitlines() if line.startswith(run + "|")]
                if steps and steps[-1].startswith(("PASS", "FAIL")):
                    break
                time.sleep(0.6)
            closed = cancelled.wait(3)
            result = dict(steps=steps, requests=counts, cancelled=closed, http=Handler.protocol_version,
                          keep_alive=keep_alive, errors=errors)
            assert steps == ["both", "cache", "retry", "change", "disposeA", "disposeB", "PASS"], result
            assert not errors and closed and counts["entered"] >= 1, result
            assert {k: v for k, v in counts.items() if k != "entered"} == dict(a=1, b=3, slow=1, app=3), result
            return result
        finally:
            adb("reverse", "--remove", "tcp:" + port)
            server.shutdown()


def launch(adb, package, *args):
    result = adb("shell", "am", "start", "-S", "-W", "-n", package + "/example.MainActivity", *args)
    assert "Status: ok" in result, result


def offline(adb, package):
    def screen(*expected):
        deadline = time.monotonic() + 18
        labels = {}
        while time.monotonic() < deadline:
            out = adb("exec-out", "uiautomator", "dump", "/dev/tty")
            if "</hierarchy>" not in out:
                time.sleep(.4)
                continue
            nodes = ET.fromstring(out[:out.index("</hierarchy>") + 12])
            labels = {label: node.get("bounds") for node in nodes.iter("node")
                      if node.get("package") == package
                      for label in (node.get("text"), node.get("content-desc")) if label}
            if all(key in labels for key in expected):
                return labels
        raise AssertionError((expected, labels))

    def tap(label, *expected):
        nonlocal current
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", current[label]))
        adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
        current = screen(*expected)

    launch(adb, package, "-a", "android.intent.action.MAIN", "-c",
           "android.intent.category.LAUNCHER", "-f", "0x10200000")
    current = screen("Готово · z200", "Вокзал", "Две остановки", "Масштаб")
    tap("Вокзал", "Выбран вокзал")
    tap("Две остановки", "Парк и Сад")
    tap("Масштаб", "Готово · z175")
    tap("Закрыть", "Нет активной карты")
    tap("Вернуть", "Готово · z175", "Парк и Сад")
    pid = adb("shell", "pidof", package).strip()
    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    # Under load the launcher transition can outlast a fixed sleep. Android
    # ignores am kill until the process is safely in the background.
    deadline = time.monotonic() + 20
    while time.monotonic() < deadline:
        time.sleep(.6)
        adb("shell", "am", "kill", package)
        try:
            current_pid = adb("shell", "pidof", package).strip()
        except subprocess.CalledProcessError as error:
            if error.returncode != 1 or error.output:
                raise
            current_pid = ""
        if not current_pid:
            break
        assert current_pid == pid, "process restarted before launcher"
    else:
        raise AssertionError(f"{package} stayed alive after going Home")
    out = adb("shell", "am", "start", "-W", "-a", "android.intent.action.MAIN", "-c",
              "android.intent.category.LAUNCHER", "-f", "0x10200000", "-n", package + "/example.MainActivity")
    assert "Status: ok" in out, out
    assert pid and pid != adb("shell", "pidof", package).strip(), "process did not restart"
    screen("Готово · z175", "Парк и Сад", "Вокзал", "Две остановки")
    return ["ready", "marker", "cluster", "zoom", "remove", "restore", "process restart"]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("work", type=Path)
    parser.add_argument("command", choices=("prepare", "ui", "network"))
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--serial")
    parser.add_argument("--project", choices=("android", "kmp", "android-local", "kmp-local"))
    parser.add_argument("--variant", choices=("debug", "release"), default="debug")
    parser.add_argument("--lab", action="store_true")
    parser.add_argument("--keep-alive", action="store_true")
    parser.add_argument("--http10", action="store_true", help="Send HTTP/1.0 without Connection by default")
    args = parser.parse_args()
    base = args.work.resolve() / "fixture"
    if args.command == "prepare":
        return prepare(base)
    if not args.project or not args.serial:
        parser.error("Specify --project and --serial")
    if args.command == "network" and (not args.lab or args.project.endswith("-local")):
        parser.error("Network tests require a network project built with the lab resources")
    package = "dev.tilemap.check." + args.project.replace("-", ".") + (".lab" if args.lab else "")
    apk = args.work / args.project / "app/build/outputs/apk" / args.variant / ("app-" + args.variant + ".apk")

    def adb(*params):
        return subprocess.check_output([args.adb, "-s", args.serial, *params],
                                       timeout=300 if params[0] == "install" else 75).decode("utf8", "replace")

    assert apk.is_file(), apk
    install = adb("install", "-r", str(apk))
    assert "Success" in install, install
    result = dict(package=package, variant=args.variant, api=adb("shell", "getprop", "ro.build.version.sdk").strip())
    try:
        result[args.command] = (
            probe(adb, package, base, args.keep_alive, args.http10)
            if args.command == "network" else offline(adb, package)
        )
        print(json.dumps(result, ensure_ascii=False), flush=True)
    finally:
        adb("shell", "am", "force-stop", package)


if __name__ == "__main__":
    main()
