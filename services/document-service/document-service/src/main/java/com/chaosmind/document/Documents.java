package com.chaosmind.document;

import java.io.IOException;
import java.security.*;
import java.util.*;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;

@Service
class Documents {
    private final Versions versions;
    private final S3Client storage;
    private final String bucket;

    private final UploadJournal journal;

    Documents(Versions versions, UploadJournal journal, S3Client storage, @Value("${storage.bucket}") String bucket) {
        this.journal = journal;
        this.versions = versions;
        this.storage = storage;
        this.bucket = bucket;
    }

    enum Visibility { PUBLIC, PRIVATE }

    Metadata upload(MultipartFile file, UUID key, Visibility visibility) throws IOException {
        return store(file, key, null, visibility);
    }

    Metadata append(UUID id, MultipartFile file, UUID key) throws IOException {
        Document parent = latest(id).document;
        if (!parent.ownerId.equals(EmployeeService.actor())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return store(file, key, id, Visibility.valueOf(parent.classification));
    }

    private Metadata store(MultipartFile file, UUID key, UUID parent, Visibility visibility)
            throws IOException {
        String name = file.getOriginalFilename();
        if (file.isEmpty() || name == null || !name.matches("[a-zA-Z0-9][a-zA-Z0-9._ -]{0,149}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Empty file or invalid filename");
        }
        byte[] bytes = file.getBytes();
        String type = Objects.requireNonNullElse(file.getContentType(), "application/octet-stream");
        if (type.length() > 150) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var version = new DocumentVersion(name, type, bytes.length, digest(bytes));
        version.document.ownerId = EmployeeService.actor();
        version.document.classification = visibility.name();
        version.requestId = key;
        if (key != null) {
            String fingerprint = parent + "|" + visibility + "|" + name + "|" + version.checksum + "|" + type;
            var previous = journal.reserve(version.document.ownerId, key, fingerprint, version.objectKey);
            if (previous != null) return previous;
        }
        try {
            journal.begin(version.objectKey);
            storage.putObject(r -> r.bucket(bucket).key(version.objectKey), RequestBody.fromBytes(bytes));
            return parent == null ? journal.publish(version) : journal.publishRevision(parent, version);
        } catch (RuntimeException failure) {
            // A lost commit acknowledgement can mean the row exists. Never blindly delete its bytes.
            LoggerFactory.getLogger(Documents.class).warn("Check possible orphan key={}", version.objectKey);
            if (key != null) {
                try {
                    journal.release(version.objectKey);
                } catch (RuntimeException unavailable) {
                    failure.addSuppressed(unavailable);
                }
            }
            throw failure;
        }
    }

    List<Metadata> list(int page, String query, boolean mine) {
        return versions.latest(EmployeeService.actor(), query.strip(), mine, PageRequest.of(page, 25))
                .stream().map(Metadata::from).toList();
    }

    DocumentVersion latest(UUID id) {
        return versions.findFirstByDocumentIdOrderByRevisionDesc(id)
                .filter(this::visible)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    record Download(String filename, byte[] bytes) {}

    private boolean visible(DocumentVersion version) {
        return "PUBLIC".equals(version.document.classification)
                || EmployeeService.actor().equals(version.document.ownerId);
    }

    List<Metadata> history(UUID id, int page) {
        latest(id);
        return versions.findByDocumentIdOrderByRevisionDesc(id, PageRequest.of(page, 25))
                .stream().map(Metadata::from).toList();
    }

    DocumentVersion revision(UUID id, int number) {
        return versions.findByDocumentIdAndRevision(id, number)
                .filter(this::visible)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    Download download(UUID id) {
        return read(id, latest(id));
    }

    Download download(UUID id, int number) {
        return read(id, revision(id, number));
    }

    private Download read(UUID id, DocumentVersion version) {
        byte[] bytes;
        try {
            bytes = storage.getObjectAsBytes(r -> r.bucket(bucket).key(version.objectKey)).asByteArray();
        } catch (software.amazon.awssdk.core.exception.SdkException unavailable) {
            LoggerFactory.getLogger(Documents.class).warn("Document object read failed");
            throw unavailable;
        }
        if (bytes.length != version.sizeBytes || !digest(bytes).equals(version.checksum)) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Invalid stored content");
        }
        versions.countAccess(id);
        return new Download(version.filename, bytes);
    }

    private static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
