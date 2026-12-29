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


def answer(question, passage):
    import numpy as np
    import onnxruntime as ort
    from tokenizers import Tokenizer

    tokenizer = Tokenizer.from_file(verified("flan.json",
        "d7af4599a1914d04aaf44839418757f40ccca4c78033edeba369484978378335"))
    prompt = (f"Read the following paragraph and answer the question. If the answer is not "
              f"in the paragraph, say unknown.\n\n{passage}\n\nQuestion: {question}\nAnswer:")
    ids = np.array([tokenizer.encode(prompt).ids], dtype=np.int64)
    if ids.shape[1] > 512:
        return "unknown"
    options = ort.SessionOptions()
    options.intra_op_num_threads = 2
    encoder = ort.InferenceSession(verified("encoder.onnx",
        "968ce399b8dcdfd4c36833db51e9f78f327f7272ee9e2777fc2b3c8693208e90"),
        options, providers=["CPUExecutionProvider"])
    decoder = ort.InferenceSession(verified("decoder.onnx",
        "7f090cbd1281a9c896a070b424ceb18df45da6e78d16895a14c72387708db216"),
        options, providers=["CPUExecutionProvider"])
    mask = np.ones_like(ids)
    hidden = encoder.run(None, {"input_ids": ids, "attention_mask": mask})[0]
    tokens = [0]
    for _ in range(48):
        logits = decoder.run(["logits"], {"input_ids": np.array([tokens], dtype=np.int64),
                             "encoder_hidden_states": hidden, "encoder_attention_mask": mask})[0]
        token = int(logits[0, -1].argmax())
        if token == 1:
            return tokenizer.decode(tokens[1:])
        tokens.append(token)
    return "unknown"


if __name__ == "__main__":
    lines = sys.stdin.buffer.read(100_000).splitlines()
    if not 2 <= len(lines) <= 49:
        sys.exit(1)
    texts = [base64.b64decode(line, validate=True).decode("utf-8") for line in lines]
    if sys.argv[1:] == ["--answer"] and len(texts) == 2:
        print(base64.b64encode(answer(*texts).encode("utf-8")).decode("ascii"))
    else:
        for score in scores(texts):
            print(float(score))
