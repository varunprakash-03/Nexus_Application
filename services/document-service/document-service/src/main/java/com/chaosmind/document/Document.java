package com.chaosmind.document;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "documents")
class Document {
    @Id @GeneratedValue UUID id;
    String ownerId;
    String classification = "PUBLIC";
    long accessCount;
    Instant createdAt = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    Instant updatedAt = createdAt;
}
