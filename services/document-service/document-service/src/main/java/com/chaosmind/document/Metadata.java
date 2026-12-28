package com.chaosmind.document;

import java.time.Instant;
import java.util.UUID;

record Metadata(UUID id, String ownerId, String classification, long accessCount,
                Instant createdAt, Instant updatedAt, int version, Instant versionCreatedAt, String filename,
                String contentType, long sizeBytes, String checksum) {
    static Metadata from(DocumentVersion v) {
        Document d = v.document;
        return new Metadata(d.id, d.ownerId, d.classification, d.accessCount, d.createdAt,
                d.updatedAt, v.revision, v.createdAt, v.filename, v.contentType, v.sizeBytes, v.checksum);
    }
}
