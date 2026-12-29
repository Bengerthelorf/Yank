"""Export the five-way Qwen adapter for Yank's separate Android model download (offline)."""
import argparse
import json
from pathlib import Path
import struct
import sys

import mlx.core as mx
import numpy as np
import onnx
from onnx import TensorProto as T, helper as h, numpy_helper
from safetensors import safe_open

from probe import encode, PROMPT
from transformers import AutoTokenizer


def tokenizer_files(directory, out):
    # Convert byte BPE to sorted merge pairs. The app binary-searches a memory-mapped table.
    tokenizer = AutoTokenizer.from_pretrained(directory, local_files_only=True)
    model = json.loads((directory / "tokenizer.json").read_text())["model"]
    vocab = model["vocab"]
    marker = "YANKSPAN"
    messages = [{"role": "system", "content": PROMPT}, {"role": "user", "content": marker}]
    before, after = tokenizer.apply_chat_template(messages, add_generation_prompt=True, tokenize=False).split(marker)
    prefix, suffix = [tokenizer.encode(part, add_special_tokens=False) for part in [before, after]]
    for sample in ["取件码【2087】", "请凭【Q106】取餐", "Queue No. 【005】"]:
        assert encode(tokenizer, sample) == prefix + tokenizer.encode(sample, add_special_tokens=False) + suffix
    order = list(range(33, 127)) + list(range(161, 173)) + list(range(174, 256))
    symbols = {v: chr(v) for v in order}
    for v in range(256):
        if v not in symbols:
            symbols[v] = chr(256 + len(symbols) - len(order))
    pairs = []
    for rank, merge in enumerate(model["merges"]):
        first, second = merge.split(" ") if isinstance(merge, str) else merge
        pairs.append((vocab[first], vocab[second], rank, vocab[first + second]))
    with (out / "merges.bin").open("xb") as f:
        for arr in [prefix, suffix, [vocab[symbols[v]] for v in range(256)]]:
            f.write(struct.pack("<I", len(arr)))
            f.write(np.array(arr, dtype="<i4").tobytes())
        f.write(np.asarray(sorted(pairs), dtype="<i4").tobytes())
    return [tokenizer.encode(ch, add_special_tokens=False)[0] for ch in "ABCDE"]


def unpack_embeddings(weights, out, labels):
    # Individual embedding rows are read from the memory map. Do not expand a 152k x 896 table.
    raw = np.asarray(weights.get_tensor("model.embed_tokens.weight")).view(np.uint8)
    scales = np.asarray(weights.get_tensor("model.embed_tokens.scales").astype(mx.float32))
    offsets = np.asarray(weights.get_tensor("model.embed_tokens.biases").astype(mx.float32))
    with (out / "embeddings.bin").open("xb") as f:
        for i in range(0, len(raw), 4096):
            rows = slice(i, i + 4096)
            f.write(np.concatenate([raw[rows], scales[rows].view(np.uint8), offsets[rows].view(np.uint8)], 1).tobytes())
    values = np.stack([raw[labels] & 15, raw[labels] >> 4], axis=-1).reshape(5, 14, 64)
    return (values * scales[labels, :, None] + offsets[labels, :, None]).reshape(5, 896).T


def export(directory, adapter, out):
    config = json.loads((directory / "config.json").read_text())
    assert config["model_type"] == "qwen2" and config["hidden_size"] == 896
    assert config["num_hidden_layers"] == 24 and config["num_key_value_heads"] == 2
    assert config["quantization"]["bits"] == 4 and config["quantization"]["group_size"] == 64
    assert config["tie_word_embeddings"] and config["rope_theta"] == 1_000_000
    out.mkdir(parents=True, exist_ok=False)
    labels = tokenizer_files(directory, out)
    graph = h.make_graph([], "YankQwen", [
        h.make_tensor_value_info(name, T.FLOAT, shape) for name, shape in [
            ("tokens", ["length", 896]), ("cos", ["length", 1, 1, 32]),
            ("sin", ["length", 1, 1, 32]), ("mask", ["length", "length"])
        ]
    ], [h.make_tensor_value_info("probabilities", T.FLOAT, [5])])

    def var(data, dtype=None):
        name = f"w{len(graph.initializer)}"
        graph.initializer.append(numpy_helper.from_array(np.asarray(data, dtype=dtype), name))
        return name

    def op(kind, *inputs, name=None, **attrs):
        name = name or f"h{len(graph.node)}"
        graph.node.append(h.make_node(kind, list(inputs), [name], **attrs))
        return name

    def reshape(x, *dims):
        return op("Reshape", x, var(dims, np.int64))

    def rotary(x):
        left, right = f"l{len(graph.node)}", f"r{len(graph.node)}"
        graph.node.append(h.make_node("Split", [x], [left, right], axis=3))
        r1 = op("Sub", op("Mul", left, "cos"), op("Mul", right, "sin"))
        r2 = op("Add", op("Mul", right, "cos"), op("Mul", left, "sin"))
        return op("Concat", r1, r2, axis=3)

    with safe_open(directory / "model.safetensors", framework="mlx") as weights, safe_open(adapter, framework="mlx") as lora:
        label_weight = var(unpack_embeddings(weights, out, labels))
        eps = var(config["rms_norm_eps"], np.float32)
        scale = var(0.125, np.float32)
        adapter_keys = set(lora.keys())
        assert len(adapter_keys) == 24
        def fp(name, store=weights):
            return np.array(store.get_tensor(name).astype(mx.float32))

        def norm(x, key):
            mean = op("ReduceMean", op("Mul", x, x), axes=[-1], keepdims=1)
            return op("Mul", op("Div", x, op("Sqrt", op("Add", mean, eps))), var(fp(key + ".weight")))

        def linear(x, key, bias=False):
            low_rank = key + ".lora_a" in adapter_keys
            src = key + ".linear" if low_rank else key
            # Adapter training wrapped the original linear layers, but the base file did not.
            if src + ".weight" not in weights.keys():
                src = key
            raw = np.asarray(weights.get_tensor(src + ".weight")).view(np.uint8)
            n, k_bytes = raw.shape
            s = fp(src + ".scales")
            zero = np.divide(-fp(src + ".biases"), s, out=np.zeros_like(s), where=s != 0)
            assert np.max(np.abs(zero - np.rint(zero))) < .05 and np.min(zero) > -.05 and np.max(zero) < 15.05
            zero = np.rint(zero).astype(np.uint8)
            packed = zero[:, 0::2] | (zero[:, 1::2] << 4)
            y = op("MatMulNBits", x, var(raw.reshape(n, -1, 32)), var(s), var(packed),
                   K=k_bytes * 2, N=n, bits=4, block_size=64, accuracy_level=1, domain="com.microsoft")
            if bias:
                y = op("Add", y, var(fp(src + ".bias")))
            if low_rank:
                a = var(fp(key + ".lora_a", lora))
                b = var(fp(key + ".lora_b", lora) * 4.)
                y = op("Add", y, op("MatMul", op("MatMul", x, a), b))
                adapter_keys.difference_update([key + ".lora_a", key + ".lora_b"])
            return y

        x = "tokens"
        for i in range(24):
            prefix = f"model.layers.{i}."
            a = norm(x, prefix + "input_layernorm")
            q, k, v = [linear(a, prefix + "self_attn." + name + "_proj", True) for name in "qkv"]
            q = op("Transpose", rotary(reshape(q, -1, 2, 7, 64)), perm=[1, 2, 0, 3])
            k = op("Transpose", rotary(reshape(k, -1, 2, 1, 64)), perm=[1, 2, 3, 0])
            v = op("Transpose", reshape(v, -1, 2, 1, 64), perm=[1, 2, 0, 3])
            scores = op("Add", op("Mul", op("MatMul", q, k), scale), "mask")
            attended = op("MatMul", op("Softmax", scores, axis=-1), v)
            merged = reshape(op("Transpose", attended, perm=[2, 0, 1, 3]), -1, 896)
            x = op("Add", x, linear(merged, prefix + "self_attn.o_proj"))
            z = norm(x, prefix + "post_attention_layernorm")
            gate, up = [linear(z, prefix + "mlp." + name + "_proj") for name in ("gate", "up")]
            ff = op("Mul", op("Mul", gate, op("Sigmoid", gate)), up)
            x = op("Add", x, linear(ff, prefix + "mlp.down_proj"))
        assert not adapter_keys
        final = norm(op("Gather", x, var(-1, np.int64), axis=0), "model.norm")
        op("Softmax", op("MatMul", final, label_weight), axis=0, name="probabilities")

    model = h.make_model(graph, producer_name="yank", ir_version=9, opset_imports=[
        h.make_opsetid("", 17), h.make_opsetid("com.microsoft", 1)])
    del graph
    onnx.save_model(model, out / "selector.onnx")
    print({f.name: f.stat().st_size for f in out.iterdir()})


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("directory", type=Path)
    parser.add_argument("adapter", type=Path)
    parser.add_argument("out", type=Path)
    export(**vars(parser.parse_args()))
