# 0018 · Local passage retrieval during outages

The authenticated continuity service handles `GET /api/backup/passages?q=...` using only the backup database. The same shared-only selection and 24-hour expiry described in [ADR 0005](0005-continuity.md) apply. A repeatable-read transaction keeps the state and copies consistent. A failed source check retains the previous snapshot. A permission change can take until the next successful scan or expiry to take effect. Keep restricted documents outside this store.

For the 20 MiB prototype, scan copies on demand to avoid maintaining a second index through replacement and revocation. Each search can read the entire cache. Check SHA-256 before decoding UTF-8 text/plain. Skip malformed bytes and NUL-containing files. The media type is a filter and cannot establish that a file is safe. Display excerpts as text. Search phrases appear in URLs, so use fictional data only.

Match a literal phrase of 1–150 characters ignoring case. Return the first hit per file in up to ten recent files, with around 120 characters of context on either side. The cited line counts from one and identifies the match. The existing download route checks the ID, revision, expiry and digest again. No results can mean an unsupported format or a failed integrity check. Filename search remains independent.

No provider receives files or queries. Before adding semantic retrieval, test whether it improves recall on paraphrased questions and verify that revoked or superseded chunks cannot appear in answers.

## Interview practice

- How could a stale vector index reveal a revoked passage even when downloads are blocked?
- At what measured query volume would indexing be worth the additional synchronization work?
