"""Precompute ONLY the immutable system prompt of the local five-class selector."""
import argparse
from pathlib import Path
import shutil
import struct

import numpy as np
import onnx
import onnxruntime as ort
from onnx import TensorProto as T, helper as h, numpy_helper

from verify import arrays


def cache_prompt(source: Path, destination: Path):
    with (source / "merges.bin").open("rb") as stream:
        n, = struct.unpack("<I", stream.read(4))
        prefix = np.frombuffer(stream.read(4 * n), "<i4")
    embeddings = np.memmap(source / "embeddings.bin", dtype=np.uint8, mode="r").reshape(-1, 560)
    model = onnx.load(source / "selector.onnx")
    assert model.graph.name == "YankQwen" and not model.metadata_props
    graph = model.graph
    # Derive the key and value names from the attention operators in export.py.
    transposed = {op.output[0]: tuple(op.attribute[0].ints)
                  for op in graph.node if op.op_type == "Transpose"}
    targets = {}
    for node in graph.node:
        if node.op_type == "MatMul" and node.input[1] in transposed:
            name = node.input[1]
            axis = {(1, 2, 3, 0): 3, (1, 2, 0, 3): 2}[transposed[name]]
            targets[name] = axis
            shape = [2, 1, 64, n] if axis == 3 else [2, 1, n, 64]
            graph.output.append(h.make_tensor_value_info(name, T.FLOAT, shape))
    assert list(targets.values()) == [3, 2] * 24
    settings = ort.SessionOptions()
    settings.intra_op_num_threads = 2
    settings.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_BASIC
    settings.add_session_config_entry("session.disable_prepacking", "1")
    session = ort.InferenceSession(model.SerializeToString(), settings, providers=["CPUExecutionProvider"])
    cached = session.run(list(targets), arrays(prefix, embeddings))
    del session
    del graph.output[1:]
    nodes = []
    cache = dict(zip(targets, cached, strict=True))
    for node in graph.node:
        if node.op_type == "MatMul" and node.input[1] in cache:
            name = node.input[1]
            matrix = cache.pop(name)
            assert matrix.shape[targets[name]] == n and np.isfinite(matrix).all()
            graph.initializer.append(numpy_helper.from_array(matrix, name + "_prefix"))
            nodes.append(h.make_node("Concat", [name + "_prefix", name], [name + "_all"], axis=targets[name]))
            node.input[1] = name + "_all"
        nodes.append(node)
    assert not cache
    del graph.node[:]
    graph.node.extend(nodes)
    assert graph.input[3].name == "mask"
    graph.input[3].type.tensor_type.shape.dim[1].dim_param = "total"
    h.set_model_props(model, {"yank.prefix": str(n)})
    destination.mkdir(parents=True, exist_ok=False)
    for filename in ["embeddings.bin", "merges.bin"]:
        shutil.copyfile(source / filename, destination / filename)
    onnx.save_model(model, destination / "selector.onnx")
    print("Cached prompt tokens", n, "added bytes", sum(m.nbytes for m in cached))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("source", type=Path)
    parser.add_argument("destination", type=Path)
    cache_prompt(**vars(parser.parse_args()))
