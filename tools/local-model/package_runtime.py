"""Stage the exact ARM64 ORT engine and notices in a new Hub directory, entirely offline."""
import argparse
import gzip
import hashlib
from pathlib import Path
import zipfile

VERSION = "1.32.0"
AAR_SHA = "8e8dbb412ed4939675a157702f0c1e3621b436a645af7f7244536ac20bfad628"
SO_SHA = "cdb41e8b7d0e3cb5e000c705e9904979c3b11de6e4614d2e4398e04ae8dcb1bb"
GZIP_SHA = "b28e25108139cd88e1b8f8cb2bb1011a5a1f5f2221661cf92817c58b688f2c4e"
LICENSE_SHA = "2f07c72751aed99790b8a4869cf2311df85a860b22ded05fa22803587a48922c"
NOTICE_SHA = "d8696258afcf9df7827a5e01d6b6d55ee9b461b4e82020f5f48242deb9cc2270"
ROOT = Path(__file__).resolve().parents[2]


def verified(data, expected):
    if hashlib.sha256(data).hexdigest() != expected:
        raise ValueError(f"SHA-256 mismatch, expected {expected}. Check the inputs and compression version.")
    return data


def build(aar, notices, output):
    binding = (ROOT / "app/src/main/java/homes/snaix/app/yank/domain/model/OnnxEngine.kt").read_text()
    if not all(value in binding for value in (VERSION, SO_SHA, GZIP_SHA)):
        raise ValueError("The Android binding does not match this export.")
    verified(aar.read_bytes(), AAR_SHA)
    with zipfile.ZipFile(aar) as archive:
        engine = verified(archive.read("jni/arm64-v8a/libonnxruntime.so"), SO_SHA)
    license_text = verified((ROOT / "app/src/main/assets/licenses/ONNXRuntime-LICENSE.txt").read_bytes(), LICENSE_SHA)
    third_party = verified(notices.read_bytes(), NOTICE_SHA)
    repo_dir = output / "runtime" / VERSION
    (repo_dir / "arm64-v8a").mkdir(parents=True, exist_ok=False)
    payload = repo_dir / "arm64-v8a/libonnxruntime.so.gz"
    with payload.open("xb") as sink, gzip.GzipFile(filename="", mode="wb", fileobj=sink, mtime=0, compresslevel=9) as gz:
        gz.write(engine)
    verified(gzip.decompress(verified(payload.read_bytes(), GZIP_SHA)), SO_SHA)
    (repo_dir / "LICENSE").write_bytes(license_text)
    (repo_dir / "ThirdPartyNotices.txt").write_bytes(third_party)
    # The Hub registers the large archive by its exact path.
    attrs = output / ".gitattributes"
    pattern = f"runtime/{VERSION}/arm64-v8a/libonnxruntime.so.gz filter=lfs diff=lfs merge=lfs -text\n"
    if not attrs.exists() or pattern not in attrs.read_text().splitlines(keepends=True):
        with attrs.open("a", encoding="utf-8") as rules:
            rules.write(pattern)
    (repo_dir / "README.md").write_text(f"""# ONNX Runtime {VERSION} for Android ARM64

Yank's standalone Android APK downloads this optional inference engine only when
the user chooses to install offline suggestions. Basic OCR and rules work without it.

The gzip payload contains the unmodified `jni/arm64-v8a/libonnxruntime.so` from
[Microsoft's Android AAR](https://repo.maven.apache.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/{VERSION}/onnxruntime-android-{VERSION}.aar).
The APK contains the matching Java classes and JNI bridge. Model data and the
engine have separate licenses. See [MIT license](LICENSE) and
[third-party notices](ThirdPartyNotices.txt) for the engine.

| File | Bytes | SHA-256 |
| --- | ---: | --- |
| Android AAR | {aar.stat().st_size} | `{AAR_SHA}` |
| arm64-v8a/libonnxruntime.so.gz | {payload.stat().st_size} | `{GZIP_SHA}` |
| libonnxruntime.so | {len(engine)} | `{SO_SHA}` |
""", encoding="utf-8")
    print("Verified runtime package", repo_dir, payload.stat().st_size, "download bytes")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("aar", type=Path)
    parser.add_argument("notices", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    build(args.aar, args.notices, args.output)
