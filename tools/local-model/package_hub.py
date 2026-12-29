"""Prepare a local Hugging Face repository directory. No account or network is used."""
import argparse
import hashlib
from pathlib import Path
import re
import shutil

TOOLS = Path(__file__).resolve().parent
SPEC = TOOLS.parents[1] / "app/src/main/java/homes/snaix/app/yank/domain/model/ModelPack.kt"


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def build(source, output):
    spec = SPEC.read_text()
    files = re.findall(r'ModelFile\("([\w.]+)", (\d+), "([0-9a-f]{64})"\)', spec)
    assert {name for name, _, _ in files} == {"selector.onnx", "merges.bin", "embeddings.bin"}
    for name, size, expected in files:
        path = source / name
        if path.stat().st_size != int(size) or digest(path) != expected:
            raise ValueError(f"{name} does not match the APK. Review the new export and its version before packaging.")
    output.mkdir(parents=True, exist_ok=False)
    (output / "yank").mkdir()
    lines = []
    for name, _, expected in files:
        target = output / "yank" / name
        shutil.copyfile(source / name, target)
        assert digest(target) == expected
        lines.append(f"{expected}  yank/{name}\n")
    (output / "SHA256SUMS").write_text("".join(lines))
    shutil.copyfile(TOOLS / "licenses/Qwen-LICENSE.txt", output / "LICENSE")
    shutil.copyfile(TOOLS / "licenses/NOTICE.txt", output / "NOTICE.txt")
    shutil.copyfile(TOOLS / "model-card.md", output / "README.md")
    (output / ".gitattributes").write_text(
        "*.onnx filter=lfs diff=lfs merge=lfs -text\n*.bin filter=lfs diff=lfs merge=lfs -text\n")
    print("Verified local repository:", output, sum(int(size) for _, size, _ in files), "model bytes")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    build(**vars(parser.parse_args()))
