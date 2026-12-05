"""Local paths shared by the emulator QA scripts."""
import os
from pathlib import Path
from shutil import which

ROOT = Path(__file__).resolve().parents[1]
sdk = Path(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or ROOT / ".tooling/android-sdk")
ADB = sdk / "platform-tools/adb"
if not ADB.is_file():
    ADB = which("adb") or str(ADB)
SERIAL = os.environ.get("ANDROID_SERIAL", "emulator-5556")
if not SERIAL.startswith("emulator-"):
    raise ValueError("QA scripts require an Android emulator")
OUT = ROOT / ".tooling/qa-results"
OUT.mkdir(parents=True, exist_ok=True)
