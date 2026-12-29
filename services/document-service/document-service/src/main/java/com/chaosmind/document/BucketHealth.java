package com.chaosmind.document;

import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;

@RestController
class BucketHealth {
    private final S3Client storage;
    private final String bucket;

    BucketHealth(S3Client storage, @Value("${storage.bucket}") String bucket) {
        this.storage = storage;
        this.bucket = bucket;
    }

    @GetMapping("/api/health/storage")
    ResponseEntity<Map<String,String>> check() {
        try {
            storage.headBucket(request -> request.bucket(bucket)
                    .overrideConfiguration(c -> c.apiCallTimeout(Duration.ofMillis(1200))));
            return ResponseEntity.ok(Map.of("status", "UP"));
        } catch (SdkException failure) {
            return ResponseEntity.status(503).body(Map.of("status", "DOWN"));
        }
    }
}
