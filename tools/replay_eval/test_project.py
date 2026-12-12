"""Synthetic fixtures exercise the file contract only. No capture files are required."""
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from project import fingerprint, run


class ProjectTests(unittest.TestCase):
    def setUp(self):
        root = TemporaryDirectory()
        self.addCleanup(root.cleanup)
        self.path = Path(root.name) / "route.json"
        self.video = self.path.with_name("sample.mp4")
        self.video.write_bytes(bytes(4194304) + b"x")
        self.labels = self.path.with_name("labels.json")
        self.labels.write_text(json.dumps([dict(videoSeconds=1, video_fingerprint=fingerprint(self.video))]))
        self.project = dict(version=1, scene="s", route="r",
                            views=[dict(video=self.video.name, labels=self.labels.name)],
                            cases=[dict(video=self.video.name, positive=True),
                                   dict(video="negative.mp4", positive=False)])

    def check_invalid(self, message):
        self.path.write_text(json.dumps(self.project))
        with self.assertRaisesRegex(ValueError, message):
            run(self.path, "orb")

    def test_multiblock_matches_android_and_studio(self):
        self.assertEqual(fingerprint(self.video),
                         "vl1:5d090738d3950a5454a2f643223c44136d6c42662ef3cf8c62511faae3a059b5")

    def test_mismatched_labels(self):
        self.video.write_bytes(b"changed")
        self.check_invalid("指纹")

    @patch("project.load_gallery_from_video")
    def test_reject_reused_video_and_missing_negative(self, load):
        load.return_value = [unittest.mock.Mock()]
        self.check_invalid("重复文件")
        self.project["cases"].pop()
        self.check_invalid("正、负")


if __name__ == "__main__":
    unittest.main()
