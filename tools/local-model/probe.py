"""Small, offline-only experiment for classifying OCR spans. Never reads device data."""
import argparse
import collections
import json
import math
import os
from pathlib import Path
import random
import re
import time
import unicodedata
import xml.etree.ElementTree as ET

os.environ.update(HF_HUB_OFFLINE="1", TRANSFORMERS_OFFLINE="1", HF_HUB_DISABLE_TELEMETRY="1")
import mlx.core as mx
import mlx.nn as nn
import mlx.optimizers as optim
from mlx.utils import tree_flatten
from mlx_lm import load
from mlx_lm.tuner.lora import LoRALinear


LABELS = ["无关", "取餐", "快递", "排队", "券码"]
PROMPT = ("识别截图中用【】标出的号码。A 无关、已失效、验证码或订单号，B 取餐号，"
          "C 快递取件码，D 排队号，E 有效券码。只答字母。")
PATTERN = re.compile(r"(?<![A-Z0-9-])(?:[A-Z]{1,4}[ \t]*)?\d[A-Z0-9]*(?:[ \t]*-[ \t]*[A-Z0-9]+)*(?![A-Z0-9-])", re.I)


def candidates(text):
    text = unicodedata.normalize("NFKC", text).replace("【", "(").replace("】", ")")
    text = re.sub(r"[‐‑–—]", "-", text)
    text = re.sub(r"(?<=[一-龥])[ \t]+(?=[一-龥])", "", text)
    for match in PATTERN.finditer(text):
        value = re.sub(r"\s+", "", match.group()).upper()
        if not 2 <= len(value) <= 24 or re.fullmatch(r"1[3-9]\d{9}|\d{4}-\d{1,2}-\d{1,2}", value):
            continue
        prefix, suffix = text[:match.start()], text[match.end():]
        if re.search(r"\d[.:]$", prefix) or re.match(r"[.:]\d", suffix):
            continue
        yield value, f"{prefix[-54:]}【{match.group()}】{suffix[:54]}"


def read_cases(xml_path, split):
    marker = f"YANK_{split.upper()} "
    lines = ET.parse(xml_path).getroot().findtext("system-out").splitlines()
    cases = [json.loads(s.split(marker, 1)[1]) for s in lines if s.startswith(marker)]
    if len(cases) != {"selection": 48, "confirmation": 40}[split]:
        raise ValueError("Run SelectionBenchmarkTest and pass its JUnit XML file")
    return cases


def summarize(cases, field):
    exact = tp = fp = fn = false_positive_pages = 0
    for row in cases:
        want, found = set(row["want"].items()), set(row[field].items())
        exact += int(want == found)
        tp += len(want & found)
        fp += len(found - want)
        fn += len(want - found)
        false_positive_pages += int(not want and bool(found))
    return dict(pages=len(cases), exact=exact, tp=tp, fp=fp, fn=fn,
                negative_pages_with_fp=false_positive_pages)


def encode(tokenizer, text):
    messages = [{"role": "system", "content": PROMPT}, {"role": "user", "content": text}]
    return tokenizer.encode(tokenizer.apply_chat_template(messages, add_generation_prompt=True,
                                                          tokenize=False), add_special_tokens=False)


def batch(ids):
    lengths = [len(x) for x in ids]
    # Right padding is causally invisible at each example's last real token.
    width = (max(lengths) + 15) // 16 * 16
    return (mx.array([x + [0] * (width - len(x)) for x in ids]),
            mx.array([length - 1 for length in lengths]))


def logits(model, head, ids, positions):
    hidden = model.model(ids)[mx.arange(ids.shape[0]), positions]
    return hidden.astype(mx.float32) @ head.T


def attach_adapter(model, layers=6):
    model.freeze()
    for block in model.layers[-layers:]:
        for projection in ("q_proj", "v_proj"):
            base = getattr(block.self_attn, projection)
            tuned = LoRALinear.from_base(base, r=8, scale=4.0)
            setattr(block.self_attn, projection, tuned)
    params = tree_flatten(model.trainable_parameters())
    assert len(params) == 4 * layers and all("lora_" in key for key, _ in params)
    print("trainable", sum(p.size for _, p in params), flush=True)


def train(model, tokenizer, head, output, paired):
    from synthetic import examples, paired_examples
    data = paired_examples() if paired else examples()
    samples = [(encode(tokenizer, text), label) for text, label in data]
    counts = collections.Counter(label for _, label in samples)
    print("training examples", len(samples), dict(counts), flush=True)
    attach_adapter(model)
    optimizer = optim.AdamW(learning_rate=1.0e-4)
    model.train()

    def loss_fn(net, inp, positions, labels):
        return nn.losses.cross_entropy(logits(net, head, inp, positions), labels, reduction="mean")

    step = nn.value_and_grad(model, loss_fn)
    rng = random.Random(930)
    start = time.monotonic()
    for epoch in range(2):
        rng.shuffle(samples)
        losses = []
        for i in range(0, len(samples), 4):
            subset = samples[i:i+4]
            ids, positions = batch([x for x, _ in subset])
            loss, gradients = step(model, ids, positions, mx.array([y for _, y in subset]))
            gradients, _ = optim.clip_grad_norm(gradients, 1.0)
            optimizer.update(model, gradients)
            mx.eval(model.trainable_parameters(), optimizer.state, loss)
            losses.append(loss.item())
            if not math.isfinite(losses[-1]):
                raise RuntimeError("Nonfinite loss")
            if len(losses) % 20 == 0:
                print(epoch + 1, len(losses), round(sum(losses[-20:]) / 20, 4),
                      round(time.monotonic() - start, 1), "s", flush=True)
    mx.save_safetensors(str(output), dict(tree_flatten(model.trainable_parameters())))
    model.eval()


def predict(model, tokenizer, head, cases):
    for row in cases:
        found, trace = {}, []
        for code, text in candidates(row["text"]):
            ids, positions = batch([encode(tokenizer, text)])
            scores = mx.softmax(logits(model, head, ids, positions), axis=-1)[0].tolist()
            best = max(range(len(scores)), key=scores.__getitem__)
            trace.append({"candidate": code, "choice": LABELS[best], "score": round(scores[best], 5)})
            if best:
                found[code] = LABELS[best]
        row["model"], row["trace"] = found, trace
        # Keep rules authoritative on explicit matches. The model can only suggest additions.
        row["suggestions"] = dict(row["rules"])
        for hit in trace:
            if hit["choice"] != LABELS[0] and hit["score"] >= 0.90:
                row["suggestions"].setdefault(hit["candidate"], hit["choice"])
    for field in ("rules", "model", "suggestions"):
        print(field, summarize(cases, field))
        for group in ("label", "context", "negative", "mixed"):
            print(" ", group, summarize([r for r in cases if r["group"] == group], field))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("weights", type=Path)
    parser.add_argument("junit", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--split", choices=["selection", "confirmation"], default="selection")
    parser.add_argument("--paired", action="store_true", help="include counterexamples with the same surrounding text")
    action = parser.add_mutually_exclusive_group()
    action.add_argument("--train", type=Path, help="write a new local LoRA adapter using only synthetic templates")
    action.add_argument("--adapter", type=Path, help="load a local adapter")
    args = parser.parse_args()
    if not args.weights.is_dir() or args.output.exists() or (args.train and args.train.exists()):
        parser.error("Supply a local checkpoint and fresh output paths")
    mx.random.seed(930)
    model, tokenizer = load(str(args.weights.resolve()))
    tokens = [tokenizer.encode(x, add_special_tokens=False) for x in "ABCDE"]
    assert all(len(t) == 1 for t in tokens) and model.args.tie_word_embeddings
    head = model.model.embed_tokens(mx.array([t[0] for t in tokens])).astype(mx.float32)
    mx.eval(head)
    if args.train:
        train(model, tokenizer, head, args.train, args.paired)
    if args.adapter:
        attach_adapter(model)
        model.load_weights(str(args.adapter), strict=False)
        model.eval()
    # The held-out cases are opened only after fitting. The five-label softmax is not calibrated.
    cases = read_cases(args.junit, args.split)
    predict(model, tokenizer, head, cases)
    with args.output.open("x", encoding="utf-8") as f:
        for row in cases:
            print(json.dumps(row, ensure_ascii=False), file=f)
    print("peak MLX arrays", mx.get_peak_memory(), "bytes")


if __name__ == "__main__":
    main()
