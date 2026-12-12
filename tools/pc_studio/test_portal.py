"""Run with python -m unittest discover -s tools/pc_studio -p test_portal.py."""
import http.client
import io
import json
import tempfile
import threading
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch

import portal


def archive(kind="recognition"):
    sink = io.BytesIO()
    with zipfile.ZipFile(sink, "w") as z:
        head = dict(type="baseline", schema=1, kind=kind, library=[], run="test", part=1,
                    created_ms=1, version="</script>")
        frame = dict(type="frame", reason="trigger", command="NONE", attempts=[], ms=1, match_ms=12)
        z.writestr("trace.jsonl", json.dumps(head) + "\n" + json.dumps(frame))
    return sink.getvalue()


class PortalTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.folder = Path(temp.name)
        self.key = portal.secrets.token_bytes(32)
        app = portal.handler("192.168.1.2", self.key, self.folder)
        httpd = portal.ThreadingHTTPServer(("127.0.0.1", 0), app)
        self.port = httpd.server_port
        self.addCleanup(httpd.server_close)
        self.addCleanup(httpd.shutdown)
        self.enterContext(patch.object(portal, "PORT", self.port))
        threading.Thread(target=httpd.serve_forever, daemon=True).start()

    def request(self, path, body=None, headers=None):
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=5)
        try:
            conn.request("GET" if body is None else "POST", path, body, headers or {})
            res = conn.getresponse()
            return res.status, res.read()
        finally:
            conn.close()

    def upload(self, raw):
        nonce = portal.secrets.token_bytes(12)
        data = nonce + portal.AESGCM(self.key).encrypt(nonce, raw, b"visionlab-sync-v1")
        status, reply = self.request("/api/sync", data)
        if status != 200:
            return status, None
        uid, mac = reply.split(b".")
        self.assertEqual(portal.base64.urlsafe_b64decode(mac),
                         portal.hmac.digest(self.key, nonce + uid, "sha256"))
        return status, uid.decode()

    def test_sync(self):
        raw = archive()
        status, uid = self.upload(raw)
        self.assertEqual(status, 200)
        self.assertEqual(self.upload(raw)[1], uid)
        self.assertEqual(len(portal.recent(self.folder)), 1)
        status, html = self.request("/r/" + uid)
        self.assertEqual(status, 200)
        self.assertIn(b'"p95_ms":12', html)
        self.assertNotIn(b'"</script>"', html)

    def test_reject(self):
        self.assertEqual(self.request("/", headers={"Host": "other.test"})[0], 403)
        self.assertEqual(self.request("/api/sync", bytes(50))[0], 403)
        self.assertEqual(self.upload(archive("calibration"))[0], 422)
        self.assertEqual(self.upload(b"bad zip")[0], 422)
        self.assertEqual(portal.recent(self.folder), [])
