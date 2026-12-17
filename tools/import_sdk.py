"""Copy only the licensed Samsung Health Data 1.1.0 AAR from a local SDK archive."""
import hashlib
import sys
import zipfile
from pathlib import Path

filename = "samsung-health-data-api-1.1.0.aar"
digest = "f5d3d83cf00b97d0bb1b1db4da076e861eb1c3e6e704d89a34e68909d2f38654"
if len(sys.argv) != 2:
    raise SystemExit("python tools/import_sdk.py samsung-health-data-sdk-1.1.0.zip")
with zipfile.ZipFile(sys.argv[1]) as archive:
    aar = archive.read("1.1.0/libs/" + filename)
if hashlib.sha256(aar).hexdigest() != digest:
    raise SystemExit("此 AAR 与已验证的构建版本不同，请核对官方文件。")
destination = Path(__file__).resolve().parents[1] / "app" / "libs" / filename
destination.parent.mkdir(parents=True, exist_ok=True)
if not destination.exists():
    destination.write_bytes(aar)
elif destination.read_bytes() != aar:
    raise SystemExit("目录中已有其他版本的同名文件，未覆盖。")
print("已校验", destination)
