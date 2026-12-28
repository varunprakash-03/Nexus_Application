package com.chaosmind.document;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "document_versions")
class DocumentVersion {
    @Id @GeneratedValue UUID id;
    @ManyToOne(optional = false, cascade = CascadeType.PERSIST)
    Document document;
    int revision = 1;
    String filename;
    String objectKey;
    @Transient UUID requestId;
    String contentType;
    long sizeBytes;
    String checksum;
    Instant createdAt;

    protected DocumentVersion() {}

    DocumentVersion(String filename, String contentType, long size, String checksum) {
        document = new Document();
        this.filename = filename;
        this.contentType = contentType;
        sizeBytes = size;
        this.checksum = checksum;
        createdAt = document.createdAt;
        objectKey = UUID.randomUUID().toString();
    }
}
