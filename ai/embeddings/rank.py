"""Single local request. Input is a question and up to 48 base64 UTF-8 passages."""
import base64
import hashlib
from pathlib import Path
import sys


def verified(name, digest):
    path = Path(__file__).resolve().parent / "model" / name
    if hashlib.sha256(path.read_bytes()).hexdigest() != digest:
        raise ValueError("Invalid model asset")
    return str(path)


def scores(texts):
    import numpy as np
    import onnxruntime as ort
    from tokenizers import Tokenizer

    tokenizer = Tokenizer.from_file(verified("tokenizer.json",
        "da0e79933b9ed51798a3ae27893d3c5fa4a201126cef75586296df9b4d2c62a0"))
    tokenizer.enable_truncation(max_length=256)
    tokenizer.enable_padding(pad_id=0, pad_token="[PAD]")
    options = ort.SessionOptions()
    options.intra_op_num_threads = 2
    session = ort.InferenceSession(verified("model.onnx",
        "afdb6f1a0e45b715d0bb9b11772f032c399babd23bfc31fed1c170afc848bdb1"),
        options, providers=["CPUExecutionProvider"])
    vectors = []
    for start in range(0, len(texts), 8):
        tokens = tokenizer.encode_batch(texts[start:start + 8])
        ids = np.array([t.ids for t in tokens], dtype=np.int64)
        mask = np.array([t.attention_mask for t in tokens], dtype=np.int64)
        hidden = session.run(None, {"input_ids": ids, "attention_mask": mask,
                                    "token_type_ids": np.zeros_like(ids)})[0]
        pooled = (hidden * mask[:, :, None]).sum(axis=1) / mask.sum(axis=1, keepdims=True)
        vectors.extend(pooled / np.linalg.norm(pooled, axis=1, keepdims=True))
    return np.asarray(vectors[1:]) @ vectors[0]


if __name__ == "__main__":
    lines = sys.stdin.buffer.read(100_000).splitlines()
    if not 2 <= len(lines) <= 49:
        sys.exit(1)
    for score in scores([base64.b64decode(line, validate=True).decode("utf-8") for line in lines]):
        print(float(score))
