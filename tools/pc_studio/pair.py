"""Provision the DEV app over an already authorized ADB connection."""
import os
from pathlib import Path
import subprocess
import sys

if __name__ == "__main__":
    root = Path(os.environ["LOCALAPPDATA"])
    adb = Path(os.environ.get("ANDROID_HOME", root / "Android/Sdk")) / "platform-tools/adb.exe"
    base = [adb, "-s", sys.argv[1]]
    app = ["run-as", "com.tsl.fsd.visionlab.dev"]
    key = (root / "VisionLab/Data/lan-pair").read_bytes()
    subprocess.run(base + ["shell", *app, "mkdir", "-p", "no_backup"], check=True)
    subprocess.run(base + ["shell", "-T", *app, "dd", "of=no_backup/lan-pair"], input=key, check=True)
    subprocess.run(base + ["shell", *app, "chmod", "600", "no_backup/lan-pair"], check=True)
    if subprocess.check_output(base + ["exec-out", *app, "cat", "no_backup/lan-pair"]) != key:
        raise RuntimeError("Pairing failed")
    print("Paired. Reopen the app settings.")
