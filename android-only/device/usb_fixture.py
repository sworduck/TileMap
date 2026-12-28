"""Build an isolated Android test app and exercise real HTTPS over a USB tunnel."""
import argparse
from collections import Counter
from datetime import datetime, timedelta, timezone
from pathlib import Path
import os
import shutil
import ssl
import subprocess
import tempfile
import threading
import time

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.x509.oid import NameOID

import run
from fixture import CASES, Fixture, ThreadingHTTPServer


def prepare(work):
    project = work / "p"
    project.mkdir()
    for name in ["app", "network", "gradle", "notices", "repository"]:
        shutil.copytree(run.ROOT / name, project / name,
                        ignore=shutil.ignore_patterns("build", ".gradle", ".kotlin", ".idea"))
    for name in ["build.gradle.kts", "settings.gradle.kts", "gradle.properties", "gradlew", "gradlew.bat"]:
        shutil.copy2(run.ROOT / name, project / name)
    gradle = project / "network/build.gradle.kts"
    gradle.write_text(gradle.read_text(encoding="utf8") +
                      '\nandroid.buildTypes.getByName("debug").applicationIdSuffix = ".lab"\n', encoding="utf8")

    debug = project / "network/src/debug"
    (debug / "res/raw").mkdir(parents=True)
    (debug / "res/xml").mkdir()
    (debug / "AndroidManifest.xml").write_text(
        '<manifest xmlns:android="http://schemas.android.com/apk/res/android">'
        '<application android:networkSecurityConfig="@xml/lab_config"/></manifest>', encoding="utf8")
    (debug / "res/xml/lab_config.xml").write_text(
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
    public = debug / "res/raw/lab.crt"
    public.write_bytes(cert.public_bytes(serialization.Encoding.PEM))
    private = work / "tls.key"
    private.write_bytes(key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                                          serialization.NoEncryption()))
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(public, private)
    private.unlink()
    wrapper = project / ("gradlew.bat" if os.name == "nt" else "gradlew")
    if os.name != "nt":
        wrapper.chmod(0o700)
    subprocess.run([str(wrapper), ":network:assembleDebug", ":network:assembleDebugAndroidTest",
                    "--max-workers=2"], cwd=project, check=True)
    return project, context


def exercise(project, context, args):
    counts = Counter()
    attempts = []
    folders = []
    completed = Counter()
    incomplete = Counter()
    lock = threading.Lock()

    class Lab(Fixture):
        def do_GET(self):
            path = self.path.split("/")
            if len(path) == 5 and path[1] in CASES and path[2:] == ["0", "0", "0.png"]:
                with lock:
                    counts[path[1]] += 1
                    if path[1] == "unavailable":
                        attempts.append(time.monotonic())
                    if path[1] == "heavy" and counts["heavy"] % 100 == 0:
                        print("Heavy requests", counts["heavy"], flush=True)
            super().do_GET()

        def record_body(self, name, success):
            with lock:
                (completed if success else incomplete)[name] += 1

        def handle(self):
            try:
                super().handle()
            except (ConnectionError, ssl.SSLEOFError):
                pass  # The timeout and oversize cases intentionally close the stream early.

    def reverse(*params):
        result = subprocess.run([run.ADB, "-s", args.serial, "reverse", *params],
                                capture_output=True, timeout=20)
        if result.returncode:
            raise SystemExit("adb reverse failed. Check the selected device and USB connection.")

    with ThreadingHTTPServer(("127.0.0.1", 0), Lab) as server:
        server.socket = context.wrap_socket(server.socket, server_side=True)
        port = server.server_port
        target = f"tcp:{port}"
        worker = threading.Thread(target=server.serve_forever, daemon=True)
        worker.start()
        try:
            reverse("--no-rebind", target, target)
            try:
                run.main(["--serial", args.serial, "--install", "--only", "network",
                                   "--fixture", f"https://localhost:{port}", "--transfers", str(args.transfers)],
                                  lab_project=project, on_folder=folders.append)
            finally:
                reverse("--remove", target)
        finally:
            server.shutdown()
            worker.join()
            pause = round(1000 * (attempts[1] - attempts[0])) if len(attempts) == 2 else -1
            if folders:
                with lock:
                    report = [f"{name}={counts[name]}" for name in sorted(CASES)] + [
                        f"retry503ms={pause}", f"heavyWritten={completed['heavy']}",
                        f"heavyAborted={incomplete['heavy']}"]
                (folders[0] / "server.txt").write_text("\n".join(report) + "\n", encoding="utf8")
    expected = {name: 1 for name in CASES}
    expected.update(heavy=args.transfers, valid=2, unavailable=2)
    if dict(counts, heavy=counts["heavy"]) != expected or pause < 950 or completed["heavy"] != args.transfers:
        raise SystemExit("Unexpected server counts or retry interval. See server.txt.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--build-only", action="store_true", help="Compile the test copy without a phone")
    mode.add_argument("--serial", help="Install/update only dev.tilemap.networkexample.lab and its test APK")
    parser.add_argument("--transfers", type=int, default=0)
    options = parser.parse_args()
    if not 0 <= options.transfers <= 100000 or (options.build_only and options.transfers):
        parser.error("Use 0..100000 transfers with a selected device")
    if options.serial and not run.ADB:
        parser.error("Set ANDROID_HOME or put adb on PATH")
    with tempfile.TemporaryDirectory(prefix="tm-") as temp:
        app, tls = prepare(Path(temp))
        if options.serial:
            exercise(app, tls, options)
