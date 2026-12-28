# 0001 · Store metadata and bytes separately

Accepted for local Phase 1.

PostgreSQL owns document identity, owner, classification, access count and timestamps. A version belongs to one document and holds its own upload name, declared media type, byte length, SHA-256, creation time and random object key. A unique document and revision pair prevents duplicate revision numbers. Highest revision wins. Only revision 1 can be created today. A single row would overwrite history on replacement.

Flyway applies numbered SQL changes. Hibernate validates mappings on startup. SeaweedFS exposes local S3 operations through the AWS Java SDK. Database blobs would simplify atomic commits but would couple file traffic and database backups.

Upload bytes first, then persist both rows in one repository transaction. A failed PUT leaves no visible metadata. A crash or uncertain commit can leave an unreferenced object. Log the key on caught failures. Deleting immediately after a timeout could break a committed row. A future worker should compare aged objects with database references and recheck before deletion.

Downloads verify bytes before an atomic SQL increment. The count measures verified reads, even if the client disconnects later. Metadata reads can work during object store outages. Buffering simplifies integrity checks for small files but memory scales with concurrent requests. Production needs bounded reads, concurrency limits and independent readiness checks.

Java records and explicit constructors keep DTOs and dependencies visible. Lombok offered little benefit here.

## Interview practice

- Where can a crash leave an orphan, and how would you test recovery?
- Why can a Java read-increment-save lose updates under concurrency?
- How would two writers safely allocate revision 2?
