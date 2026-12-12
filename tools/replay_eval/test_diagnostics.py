import csv
import json
import tempfile
import unittest
import zipfile
from pathlib import Path

from diagnostics import convert


class DiagnosticTests(unittest.TestCase):
    def test_duplicate_exports_and_partial_tail(self):
        header = dict(type="baseline", schema=1, run="run", part=1, kind="recognition",
                      version="test", created_ms=123,
                      library=[dict(pack="p", revision="a", route="r",
                                    points=[dict(index=1, command="LEFT_TURN", orb=234)])])
        hit = dict(type="frame", ms=180, reason="trigger", match_ms=11, hit=True,
                   command="LEFT_TURN", used="1/p", tts="queued",
                   attempts=[dict(ref="1/p", index=1, score=.7, orb_index=1, orb_inliers=14)])
        gated = dict(type="frame", ms=380, reason="out_of_fence", command="NONE", attempts=[])
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            bundle = root / "result.zip"
            with zipfile.ZipFile(bundle, "w") as z:
                z.writestr("trace-log.jsonl", chr(10).join(map(json.dumps, (header,hit,gated))) + chr(10) + "{")
            convert([bundle, bundle], root)
            with (root / "segments.csv").open(encoding="utf-8-sig") as f:
                row, = list(csv.DictReader(f))
            self.assertEqual([row[x] for x in ("frames","compared","commands","broken_lines")],["2","1","1","1"])
            with (root / "keyframes.csv").open(encoding="utf-8-sig") as f:
                point, = list(csv.DictReader(f))
            self.assertEqual(point["first_hit_ms"], "180")
            self.assertEqual(point["prompts"], "1")
            self.assertEqual(point["best_orb"], "14")
