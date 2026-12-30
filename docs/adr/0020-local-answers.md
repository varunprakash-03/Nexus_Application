# 0020 · Verify local answer proposals against a saved source

Keep employee questions and document content on the continuity host. The optional [FLAN-T5 Small ONNX export](https://huggingface.co/Xenova/flan-t5-small/tree/311454e83bc784267fd7eef5940ee854144abbec) runs with the existing CPU runtime. Setup verifies pinned assets. Inference checks the files again and needs no API key. The model has no tools. Only fictional questions belong in the GET endpoint because URLs may be logged.

## Decision process

1. Reuse the authenticated snapshot and hybrid ranking in ADRs 0005, 0018 and 0019. Return passages even if answering fails. Require a top hybrid score of at least 0.40 and a margin of at least 0.08 over the next file. These provisional rules cannot detect all conflicts.
2. Send the question and one top passage through the local worker's stdin. Limit generation to 48 tokens. Ranking and generation each have a six-second timeout, so a request can hold a database connection through both. Recheck the 24-hour cutoff before returning results.
3. Treat model output as a proposed fragment. Require a bounded match with word boundaries in one sentence. Reject missing or ambiguous matches and potentially clipped leading sentences. Require a number for basic quantity questions. Return the full period-terminated source sentence with its server-derived file ID, revision and line. Render it as text and reuse the authorized download route.

## Limits

The check establishes that the sentence appears in the file. A relevant-looking sentence can still be misleading or miss exceptions elsewhere. A number could describe a different quantity. The assistant cannot reconcile multiple policies. Revocation still depends on a successful synchronization or snapshot expiry. The local model sometimes proposes unsupported text, which is why displaying raw generations is prohibited.

## Interview practice

- How would you measure the trade-off between abstaining and giving a wrong answer?
- Why can a correct citation still accompany an incorrect answer?
