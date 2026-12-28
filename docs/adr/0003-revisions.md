# 0003 · Serialize publication per document

Accepted for Phase 1.3. The original V1 unique constraint on (document_id, revision) remains the final safeguard.

An append checks document existence before writing bytes. Each upload gets its own key and pending record. After PUT, UploadJournal consumes the pending row, locks the parent document for writing, then reads the highest revision in a separate statement. Under PostgreSQL READ COMMITTED that statement can see a writer that committed while this transaction waited. The insert, parent timestamp update and pending row removal commit together.

An unlocked MAX plus one could give two writers the same number. The constraint would reject one after its object was uploaded. A parent lock allows both requests to succeed without retrying the insert. Different documents use different locks. Download counter updates can wait on the same parent, so keep object transfers outside this transaction.

Highest revision wins regardless of request arrival or wall-clock timestamps. History entries combine immutable version details with current document fields. versionCreatedAt records the revision timestamp. createdAt is document creation, updatedAt is the most recent revision timestamp, and accessCount spans all versions. Offset pages may shift when writers append between reads.

Retries can still append identical content twice. An idempotency key would address ambiguous HTTP outcomes. A separate expected-version check would let editors reject stale edits.

## Interview practice

- Why does the maximum revision query follow the lock in a separate statement?
- Why keep a unique constraint if the application already takes a lock?
- How would a retry differ from an intentional upload of identical bytes?
