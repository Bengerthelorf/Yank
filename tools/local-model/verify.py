"""Compare the exported Android graph with an offline MLX run, by candidate and page."""
import argparse
import json
from pathlib import Path
import time
import numpy as np
import onnxruntime as ort

from probe import candidates, encode, LABELS, summarize
from transformers import AutoTokenizer


def arrays(tokens, embeddings, prefix=0):
    rows = embeddings[tokens]
    q = rows[:, :448]
    raw = np.stack([q & 15, q >> 4], -1).reshape(len(tokens), 14, 64)
    vectors = raw * rows[:, 448:504].view("<f4")[:, :, None] + rows[:, 504:].view("<f4")[:, :, None]
    n = len(tokens)
    angles = np.outer(np.arange(prefix, prefix+n), 1_000_000. ** (-np.arange(32) / 32.)).astype(np.float32)
    return {"tokens": vectors.reshape(n, 896), "cos": np.cos(angles)[:, None, None, :],
            "sin": np.sin(angles)[:, None, None, :], "mask": np.triu(np.full((n, n+prefix), -1.e4, np.float32), prefix+1)}


def compare(directory, assets, predictions, output):
    tokenizer = AutoTokenizer.from_pretrained(directory, local_files_only=True)
    settings = ort.SessionOptions()
    settings.intra_op_num_threads = 2
    settings.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_BASIC
    settings.add_session_config_entry("session.disable_prepacking", "1")
    embeddings = np.memmap(assets / "embeddings.bin", dtype=np.uint8, mode="r").reshape(-1, 560)
    start = time.monotonic()
    session = ort.InferenceSession(str(assets / "selector.onnx"), sess_options=settings, providers=["CPUExecutionProvider"])
    prefix = int(session.get_modelmeta().custom_metadata_map.get("yank.prefix", "0"))
    print("Fixed prefix", prefix)
    print("Session load seconds", round(time.monotonic()-start, 3), flush=True)
    same = total = 0
    results = []
    with output.open("x", encoding="utf-8") as f:
        for line in predictions.read_text().splitlines():
            row = json.loads(line)
            row["android_graph"] = {}
            row["combined"] = dict(row["rules"])
            spans = list(candidates(row["text"]))
            for (value, text), previous in zip(spans, row["trace"], strict=True):
                ids = encode(tokenizer, text)
                scores = session.run(None, arrays(ids[prefix:], embeddings, prefix))[0]
                assert np.isfinite(scores).all() and len(scores) == 5 and previous["candidate"] == value
                pred = int(np.argmax(scores))
                same += int(previous["choice"] == LABELS[pred])
                total += 1
                if pred:
                    row["android_graph"][value] = LABELS[pred]
                    if float(scores[pred]) >= .9:
                        row["combined"].setdefault(value, LABELS[pred])
                print(json.dumps(dict(text=text, ids=ids, scores=scores.tolist()), ensure_ascii=False), file=f)
            results.append(row)
    print("Agreement", same, "/", total)
    for key in ["model", "android_graph", "combined"]:
        print(key, summarize(results, key))
    print("Elapsed seconds", round(time.monotonic() - start, 1))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    for name in ["directory", "assets", "predictions", "output"]:
        parser.add_argument(name, type=Path)
    compare(**vars(parser.parse_args()))
