#!/usr/bin/env python3
"""Inspect the final Yank APK, including R8-renamed One UI XML and model isolation."""
import argparse
from pathlib import Path
import re
import struct
import subprocess
import zipfile


def require(ok, message):
    if not ok:
        raise ValueError(message)


def check_native(name, data):
    require(data[:6] == b"\x7fELF\x02\x01" and struct.unpack_from("<H", data, 18)[0] == 183,
            f"not an AArch64 ELF library: {name}")
    start, = struct.unpack_from("<Q", data, 32)
    size, count = struct.unpack_from("<HH", data, 54)
    loads = [struct.unpack_from("<IIQQQQQQ", data, start + index * size) for index in range(count)]
    loads = [p for p in loads if p[0] == 1]
    require(loads and all(p[7] >= 16384 and (p[2] - p[3]) % 16384 == 0 for p in loads),
            f"check 16 KiB alignment: {name}")


def check_archive(path, optimized):
    with zipfile.ZipFile(path) as apk:
        require(apk.testzip() is None, "APK CRC error")
        # Incremental repackaging can leave large regions outside the visible ZIP entries.
        overhead = path.stat().st_size - sum(member.compress_size for member in apk.infolist())
        require(0 <= overhead < 8 * 1024 * 1024, "unexpected APK padding, rebuild into a fresh directory")
        abis = set()
        libraries = set()
        if optimized:
            # Keep the actual signed preview and minified release within 20 decimal MB.
            require(path.stat().st_size <= 20_000_000, "optimized APK exceeds 20 MB")
        for entry in apk.infolist():
            name = entry.filename
            if name.startswith("lib/") and name.endswith(".so"):
                abis.add(name.split("/")[1])
                libraries.add(name.split("/")[-1])
                check_native(name, apk.read(name))
            require(not name.lower().endswith((".onnx", ".gguf", ".safetensors", "embeddings.bin", "merges.bin",
                                                "libonnxruntime.so", "libonnxruntime.so.gz")),
                    f"optional runtime or model in APK: {name}")
            require(not (name.startswith("assets/") and entry.file_size > 8 * 1024 * 1024),
                    f"inspect unexpectedly large asset: {name}")
        require(abis == {"arm64-v8a"}, f"unexpected ABI set: {abis}")
        codecs = {"libaom.so", "libcoder.so", "libdav1d.so", "libde265.so", "libheif.so", "libx265.so"}
        require(not (libraries & codecs), f"bundled HEIC/AVIF codecs: {libraries & codecs}")
        for lib in ("libonnxruntime4j_jni.so", "libmlkit_google_ocr_pipeline.so"):
            require(f"lib/arm64-v8a/{lib}" in apk.namelist(), f"missing runtime: {lib}")
        require(any(n.startswith("assets/mlkit-google-ocr-models/") for n in apk.namelist()),
                "missing offline OCR")


def check_ocr_registrars(apk, tools, manifest):
    # ML Kit discovers these by reflection. Assets and class names alone can survive
    # R8 even when its constructor removal makes *all* offline text recognition fail.
    registrars = set(re.findall(r'com\.google\.firebase\.components:(com\.google\.mlkit\.[\w.]+Registrar)"',
                                manifest))
    require("com.google.mlkit.vision.text.internal.TextRegistrar" in registrars,
            "missing ML Kit text registration")
    dex = subprocess.check_output([tools / "dexdump", "-l", "xml", apk])
    constructors = {name.decode() for name in re.findall(
        rb'<constructor name="[^"]+"\s+type="(com\.google\.mlkit\.[\w.]+Registrar)"'
        rb'[^>]*visibility="public"[^>]*>\s*</constructor>', dex)}
    require(registrars <= constructors,
            f"missing public zero-argument ML Kit constructor: {sorted(registrars - constructors)}")


def verify(apk, tools, qa, unsigned, preview):
    def dump(kind, *args):
        return subprocess.check_output([tools / "aapt2", "dump", kind, apk, *args], text=True)

    package = "homes.snaix.app.yank" + (".qa" if qa else "")
    manifest = dump("xmltree", "--file", "AndroidManifest.xml")
    require(f'package="{package}"' in manifest, f"wrong package, expected {package}")
    debuggable = bool(re.search(r"android:debuggable\([^)]+\)=true", manifest))
    require(not debuggable or (qa and not preview), "debuggable APK cannot be used as preview or release")
    require("ai.onnxruntime.TelemetryInitializer" not in manifest, "unexpected ORT initializer")
    blocks = re.split(r"(?m)^\s*E: ", manifest)
    require(any(s.startswith("meta-data ") and '="theming-meta"' in s and '="oneui_theme_meta"' in s
                for s in blocks), "missing Samsung theme registration")
    # Read the compiled resource name. R8 is free to shorten the internal filename.
    match = re.search(r"resource 0x\w+ xml/oneui_theme_meta\s+\(\) \(file\) (\S+)", dump("resources"))
    require(match, "missing One UI metadata resource")
    theme = dump("xmltree", "--file", match[1])
    version = re.search(r'android:versionName\([^)]+\)="([^"]+)"', manifest)
    code = re.search(r'android:versionCode\([^)]+\)=(\d+)', manifest)
    require(version and code, "version not found")
    for tag in ('E: ThemeMetaData ', 'RefName="SESL"', f'TargetPackageName="{package}"',
                f'VersionName="{version[1]}"', f'VersionCode={code[1]}\n'):
        require(tag in theme, f"theme mismatch: {tag.strip()}")
    check_archive(apk, optimized=not debuggable)
    check_ocr_registrars(apk, tools, manifest)
    subprocess.run([tools / "zipalign", "-c", "-P", "16", "4", apk], check=True)
    if not unsigned:
        subprocess.run([tools / "apksigner", "verify", "--verbose", apk], check=True)
    print(f"PASS {package} {version[1]} {apk.stat().st_size:,} bytes, SESL {match[1]}, "
          f"ARM64, 16 KiB, offline OCR and constructors, system image codecs, optional engine and weights absent, "
          f"debuggable={debuggable}, signature {'skipped (unsigned)' if unsigned else 'verified'}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--tools", required=True, type=Path, help="SDK build-tools directory")
    parser.add_argument("--qa", action="store_true", help="check the separate test package")
    parser.add_argument("--preview", action="store_true", help="require the optimized signed test package")
    parser.add_argument("--unsigned", action="store_true", help="for local unsigned release builds only")
    args = parser.parse_args()
    if args.preview:
        args.qa = True
    if args.qa and args.unsigned:
        parser.error("QA builds must be signed")
    verify(**vars(args))
