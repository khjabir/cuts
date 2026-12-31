#!/usr/bin/env python3
"""A stand-in for the host that language packs are downloaded from, for PackDownloadTest.

Run it on the computer the emulator runs on, then run the device tests:

    python3 tools/pack_test_server.py            # listens on port 8765

The emulator reaches it at http://10.0.2.2:8765. It serves made-up files whose every byte is
given by a formula, so the test can work out what should arrive without a copy of them:

    /good/<name>?size=N     the file, with support for carrying on part-way ("Range")
    /norange/<name>?size=N  the same file from a host that ignores requests to carry on
    /corrupt/<name>?size=N  the right size, the wrong bytes
    /slow/<name>?size=N     the file, slowly, so a download can be cancelled half-way
    /log                    what has been asked for so far, one request per line
    /reset                  forget the log

Given a folder as its second argument, it also serves the files in it under /mirror/, with
support for carrying on part-way. Lay the folder out like the addresses in the app's pack
catalogue (udgamlabs/Shruti-ONNX/resolve/<revision>/hi/sherpa-onnx/encode.onnx, and so on) and a
debug build told to use this host will download real packs from it; see WordsSmokeTest.

    python3 tools/pack_test_server.py 8765 /path/to/mirror
"""
import os
import sys
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

LOG = []
MIRROR = ""


def content(size: int, salt: int = 0) -> bytes:
    return bytes(((i * 131 + (i >> 7) * 17 + 89 + salt) & 0xFF) for i in range(size))


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *args):
        pass

    def do_GET(self):
        url = urlparse(self.path)
        parts = url.path.strip("/").split("/")
        if parts[0] == "log":
            return self.plain("\n".join(LOG))
        if parts[0] == "reset":
            LOG.clear()
            return self.plain("ok")
        if parts[0] == "mirror" and MIRROR:
            return self.mirror("/".join(parts[1:]))
        if len(parts) != 2 or parts[0] not in ("good", "norange", "corrupt", "slow"):
            return self.plain("not found", 404)
        mode = parts[0]
        size = int(parse_qs(url.query).get("size", ["0"])[0])
        wanted = self.headers.get("Range", "")
        LOG.append(f"{url.path} {wanted or '-'}")
        body = content(size, salt=1 if mode == "corrupt" else 0)
        start = 0
        if wanted.startswith("bytes=") and mode != "norange":
            start = int(wanted[6:].split("-")[0] or 0)
            if start >= size:
                self.send_response(416)
                self.send_header("Content-Range", f"bytes */{size}")
                self.send_header("Content-Length", "0")
                self.end_headers()
                return
            self.send_response(206)
            self.send_header("Content-Range", f"bytes {start}-{size - 1}/{size}")
        else:
            self.send_response(200)
        self.send_header("Content-Type", "application/octet-stream")
        self.send_header("Content-Length", str(size - start))
        self.end_headers()
        try:
            if mode == "slow":
                for at in range(start, size, 16 * 1024):
                    self.wfile.write(body[at:at + 16 * 1024])
                    self.wfile.flush()
                    time.sleep(0.05)
            else:
                self.wfile.write(body[start:])
        except (BrokenPipeError, ConnectionResetError):
            pass

    def mirror(self, relative: str):
        path = os.path.realpath(os.path.join(MIRROR, relative))
        if not path.startswith(os.path.realpath(MIRROR) + os.sep) or not os.path.isfile(path):
            return self.plain("not found", 404)
        size = os.path.getsize(path)
        wanted = self.headers.get("Range", "")
        LOG.append(f"/mirror/{relative} {wanted or '-'}")
        start = 0
        if wanted.startswith("bytes="):
            start = int(wanted[6:].split("-")[0] or 0)
            if start >= size:
                self.send_response(416)
                self.send_header("Content-Range", f"bytes */{size}")
                self.send_header("Content-Length", "0")
                self.end_headers()
                return
            self.send_response(206)
            self.send_header("Content-Range", f"bytes {start}-{size - 1}/{size}")
        else:
            self.send_response(200)
        self.send_header("Content-Type", "application/octet-stream")
        self.send_header("Content-Length", str(size - start))
        self.end_headers()
        try:
            with open(path, "rb") as f:
                f.seek(start)
                while True:
                    block = f.read(256 * 1024)
                    if not block:
                        break
                    self.wfile.write(block)
        except (BrokenPipeError, ConnectionResetError):
            pass

    def plain(self, text: str, code: int = 200):
        data = text.encode()
        self.send_response(code)
        self.send_header("Content-Type", "text/plain; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8765
    MIRROR = sys.argv[2] if len(sys.argv) > 2 else ""
    print(f"Serving test packs on port {port}{' and real files from ' + MIRROR if MIRROR else ''}. Stop with Ctrl-C.")
    ThreadingHTTPServer(("0.0.0.0", port), Handler).serve_forever()
