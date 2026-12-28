# 0002 · Record upload intent before writing bytes

Accepted for Phase 1.2. Supersedes the upload sequence in ADR 0001.

## Walk through a request

1. Spring MVC binds the multipart request. Documents validates the filename and computes SHA-256. Spring injects the journal, repository and S3 client through the constructor.
2. UploadJournal.begin commits a UUID key in pending_uploads before the PUT. Flyway creates this table once with V2. A database outage here prevents an untracked write.
3. Documents sends the bytes without holding a database transaction open.
4. Spring wraps UploadJournal.publish in a transaction. JdbcTemplate deletes the active pending row and Spring Data JPA inserts both metadata rows using the same database transaction. A constraint failure rolls all three changes back. A committed upload has no pending row even if the caller loses the response.

## Cleanup and races

Polling starts one minute after startup and repeats ten minutes after each run. PostgreSQL selects up to 25 records older than the one-hour grace period, including eligible retries. Report mode repeatedly shows the oldest batch. A pending record alone cannot prove bytes exist.

In enabled mode a conditional update checks for version references and marks an eligible row abandoned. Both publication and cleanup write the same row. PostgreSQL serializes those writes and rechecks their conditions. If publication commits first, cleanup finds no row. If cleanup commits first, publication cannot remove an active row and fails. Separate Spring beans ensure calls cross the transaction proxy.

The worker commits the claim before requesting S3 deletion. A crash or failed delete leaves an abandoned record eligible again after ten minutes. Retrying a delete assumes immutable, never reused keys in a dedicated unversioned bucket. A successful delete clears the record.

## Boundaries

Keep the same database, bucket and endpoint paired. The journal cannot discover historical objects, out-of-band writes or a PUT that finishes after cleanup. A paused writer exceeding the grace period could still leave bytes behind. A future read-only bucket inventory can detect these cases. Retries currently have no terminal alert. An uncertain HTTP result can also cause duplicate uploads on client retry.

## Interview practice

- Why must the claim commit before a remote delete?
- What failure remains if the process pauses before PUT for over an hour?
- How would you test simultaneous publication and cleanup with two database sessions?
