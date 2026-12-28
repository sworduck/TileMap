"""Local HTTPS fixture for PhoneMapTest. Run before assembling debug with -PtilemapLab=true."""
from collections import Counter
from datetime import datetime, timezone, timedelta
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from tempfile import TemporaryDirectory
import ssl
from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.x509.oid import NameOID

app = Path(__file__).resolve().parent / "app"
out = app / "build/phone-lab"
counts = Counter()
tiles = [(app / f"src/main/assets/city/{s}.png").read_bytes() for s in ["0/0/0","1/0/0","1/1/1"]]
assert len(set(tiles)) == 3

class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    def do_GET(self):
        if self.path not in ["/2/0/0.png", "/2/1/0.png", "/2/2/0.png"]:
            self.send_error(404)
            return
        n = int(self.path.split("/")[2])
        counts[n] += 1
        validate = n == 2 and self.headers.get("If-None-Match") == '"lab-v1"'
        status = 304 if validate else 200
        body = b"" if validate else tiles[(counts[n]-1) % len(tiles)]
        print(self.path, counts[n], status, len(body), flush=True)
        self.send_response(status)
        self.send_header("Connection","close")
        self.send_header("Content-Type", "image/png")
        self.send_header("Content-Length",str(len(body)))
        self.send_header("Cache-Control",["max-age=3600","no-store","max-age=0"][n])
        if n == 2:
            self.send_header("ETag",'"lab-v1"')
        self.end_headers()
        self.wfile.write(body)

    def log_message(self,*args):
        pass

def prepare():
    (out/"res/raw").mkdir(parents=True,exist_ok=True)
    (out/"res/xml").mkdir(exist_ok=True)
    (out/"AndroidManifest.xml").write_text(
        '<manifest xmlns:android="http://schemas.android.com/apk/res/android">'
        '<uses-permission android:name="android.permission.INTERNET"/>'
        '<application android:networkSecurityConfig="@xml/phone_local"/></manifest>',encoding="utf8")
    (out/"res/xml/phone_local.xml").write_text(
        '<network-security-config><domain-config><domain includeSubdomains="false">localhost</domain>'
        '<trust-anchors><certificates src="@raw/phone_local"/></trust-anchors>'
        '</domain-config></network-security-config>',encoding="utf8")
    now = datetime.now(timezone.utc)
    key = ec.generate_private_key(ec.SECP256R1())
    name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME,"localhost")])
    cert = (x509.CertificateBuilder().issuer_name(name).subject_name(name).public_key(key.public_key())
        .serial_number(x509.random_serial_number()).not_valid_before(now-timedelta(minutes=10))
        .not_valid_after(now+timedelta(hours=2))
        .add_extension(x509.SubjectAlternativeName([x509.DNSName("localhost")]),critical=False)
        .sign(key,hashes.SHA256()))
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    public = out/"res/raw/phone_local.crt"
    public.write_bytes(cert.public_bytes(serialization.Encoding.PEM))
    with TemporaryDirectory() as temp:
        private = Path(temp)/"localhost.key"
        private.write_bytes(key.private_bytes(serialization.Encoding.PEM,
            serialization.PrivateFormat.PKCS8,serialization.NoEncryption()))
        context.load_cert_chain(public,private)
    return context

if __name__ == "__main__":
    with ThreadingHTTPServer(("127.0.0.1",19643), Handler) as server:
        server.socket = prepare().wrap_socket(server.socket,server_side=True)
        print("READY",flush=True)
        server.timeout=1
        stop=out/"STOP"
        if stop.exists():
            stop.unlink()
        while not stop.exists():
            server.handle_request()
