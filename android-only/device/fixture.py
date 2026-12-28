"""Deterministic tile fixtures. Bind only to localhost, serve through a controlled HTTPS test origin."""
import argparse
import random
import struct
import time
import zlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


def image(side, noisy=False):
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    rng = random.Random(10)
    data = b"".join(b"\x00" + (rng.randbytes(side * 3) if noisy else b"\x30\x90\xe0" * side) for _ in range(side))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">2I5B",side,side,8,2,0,0,0))
            + chunk(b"IDAT", zlib.compress(data)) + chunk(b"IEND", b""))


VALID = image(256)
HEAVY = image(256, True)
CASES = {"valid": (200, VALID), "heavy": (200, HEAVY), "no-content": (204, b""),
         "missing": (404,b""), "denied": (403,b""), "unauthorized": (401,b""),
         "redirect": (302,b""), "limited": (429,b""), "unavailable": (503,b""),
         "oversize": (200,HEAVY), "chunked": (200,HEAVY), "bad": (200,b"not an image"),
         "wrong-size": (200,image(128)), "slow": (200,VALID)}


class Fixture(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        pass  # Do not collect IPs, request paths, cookies or user agents.

    def record_body(self, name, success):
        pass

    def do_GET(self):
        path = self.path.split("/")
        if len(path) != 5 or path[2:] != ["0","0","0.png"] or path[1] not in CASES:
            self.send_error(404)
            return
        name = path[1]
        code, data = CASES[name]
        if name == "slow":
            time.sleep(2.5)
        try:
            self.send_response(code)
            self.send_header("Cache-Control", "no-store, no-transform")
            self.send_header("Content-Type", "image/png")
            if code == 302:
                self.send_header("Location", "/valid/0/0/0.png")
            if code in (429,503):
                self.send_header("Retry-After", "1")
            if name == "chunked":
                self.send_header("Transfer-Encoding", "chunked")
            elif code != 204:
                self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            if name == "chunked":
                for i in range(0,len(data),2048):
                    part = data[i:i+2048]
                    self.wfile.write(f"{len(part):x}\r\n".encode() + part + b"\r\n")
                self.wfile.write(b"0\r\n\r\n")
            else:
                self.wfile.write(data)
            self.wfile.flush()
            self.record_body(name, True)
        except (OSError, ConnectionError):
            self.record_body(name, False)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--port",type=int,default=18731)
    port = parser.parse_args().port
    print(f"Listening at 127.0.0.1:{port}. Heavy fixture = {len(HEAVY)} payload bytes.")
    with ThreadingHTTPServer(("127.0.0.1",port),Fixture) as server:
        server.serve_forever()
