package com.chaosmind.continuity;

import java.net.URI;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.*;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

@Component
class Source implements AutoCloseable {
    record Entry(UUID id, int revision, String filename, String owner, String type, Instant modified,
                 String checksum, int size, String key, long reads, String classification,
                 boolean critical, int updates30d) {}

    @Value("${continuity.critical-ids:}")
    private Set<UUID> criticalIds = Set.of();

    private final String url;
    private final String password;
    private final S3Client storage;

    Source(@Value("${source.url}") String url, @Value("${CM_DB_PASSWORD}") String password,
           @Value("${source.endpoint}") URI endpoint, @Value("${CM_S3_SECRET}") String secret) {
        this.url = url;
        this.password = password;
        storage = S3Client.builder().endpointOverride(endpoint).forcePathStyle(true)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("nexus", secret)))
                .region(Region.US_EAST_1).overrideConfiguration(c -> c.apiCallTimeout(Duration.ofSeconds(8))).build();
    }

    List<Entry> catalog() throws SQLException {
        List<Entry> entries = new ArrayList<>();
        try (Connection connection = DriverManager.getConnection(url, "nexus", password);
             Statement query = connection.createStatement()) {
            connection.setReadOnly(true);
            query.setQueryTimeout(5);
            try (ResultSet rows = query.executeQuery("""
                    select d.id, v.revision, v.filename, d.owner_id, v.content_type, v.created_at,
                           v.checksum, v.size_bytes, v.object_key, d.access_count, d.classification,
                           (select count(*) from document_versions h
                            where h.document_id=d.id and h.revision>1
                            and h.created_at >= now()-interval '30 days')
                    from documents d cross join lateral (
                        select * from document_versions where document_id=d.id order by revision desc limit 1
                    ) v where d.classification='PUBLIC'
                    """)) {
                while (rows.next()) {
                    entries.add(new Entry(rows.getObject(1, UUID.class), rows.getInt(2), rows.getString(3),
                            rows.getString(4), rows.getString(5), rows.getTimestamp(6).toInstant(), rows.getString(7),
                            rows.getInt(8), rows.getString(9), rows.getLong(10), rows.getString(11),
                            criticalIds.contains(rows.getObject(1, UUID.class)), rows.getInt(12)));
                }
            }
        }
        return entries;
    }

    byte[] read(Entry entry) throws java.io.IOException {
        try (var stream = storage.getObject(r -> r.bucket("documents").key(entry.key()))) {
            return stream.readNBytes(entry.size() + 1);
        }
    }

    public void close() {
        storage.close();
    }
}
