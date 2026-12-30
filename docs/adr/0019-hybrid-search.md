# 0019 · Local hybrid passage ranking

Preserve the shared snapshot policy in ADRs 0005 and 0018. The authenticated GET /api/backup/questions endpoint accepts a question up to 150 characters. It scans verified shared text, returns excerpts with starting lines and retains revision-specific download checks. The transaction reads one snapshot. Permission changes during a partition are subject to the previous 24-hour limit. The controller checks expiry again after ranking.

## Retrieval

Split text into windows of roughly 384 UTF-16 units with 64 units of overlap, keeping surrogate pairs intact. Select the best 48 by query word coverage after dropping common English words. Break ties using scan order, newest file first. This bounds inference work, though a large recent file can crowd out older paraphrases. Show a limit notice whenever candidates were dropped.

Use the [quantized MiniLM export](https://huggingface.co/Xenova/all-MiniLM-L6-v2/tree/751bff37182d3f1213fa05d7196b954e230abad9) and [masked mean pooling](https://huggingface.co/sentence-transformers/all-MiniLM-L6-v2) with normalized vectors. Score with 70% cosine similarity and 30% lexical coverage. Require similarity of at least 0.35 for zero-overlap passages. These are provisional choices. Return at most ten distinct files.

## Operating limits

The Windows launcher selects a fixed local Python environment. The worker receives text over stdin and returns numeric scores only. Verify model hashes before loading. Keep one worker at a time, a six-second inference deadline and keyword fallback on contention, timeout, missing runtime or invalid scores. Each request pays model startup cost and holds a database connection during inference. Discarding vectors after each request avoids a second store of potentially revoked text. Evaluate latency, recall and database load before expanding the cache.

## Interview practice

- How could a lexical candidate limit hide a strong semantic match?
- How would you invalidate cached embeddings after a permission change?
