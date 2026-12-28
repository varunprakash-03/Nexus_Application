package com.chaosmind.document;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;

@Component
@EnableScheduling
class UploadReconciler {
    private static final Logger log = LoggerFactory.getLogger(UploadReconciler.class);
    private final UploadJournal journal;
    private final S3Client storage;
    private final String bucket;
    private final boolean deleteEnabled;

    UploadReconciler(UploadJournal journal, S3Client storage, @Value("${storage.bucket}") String bucket,
                     @Value("${storage.cleanup-enabled:false}") boolean deleteEnabled) {
        this.journal = journal;
        this.storage = storage;
        this.bucket = bucket;
        this.deleteEnabled = deleteEnabled;
    }

    @Scheduled(fixedDelayString = "PT10M", initialDelayString = "PT1M")
    void reconcile() {
        for (String key : journal.due()) {
            if (!deleteEnabled) {
                log.info("Expired upload candidate key={} (report only)", key);
                continue;
            }
            if (!journal.claim(key)) continue;
            try {
                storage.deleteObject(r -> r.bucket(bucket).key(key));
                journal.complete(key);
                log.info("Reconciled expired upload key={}", key);
            } catch (SdkException failure) {
                log.warn("Retry expired upload cleanup key={} cause={}", key, failure.getClass().getSimpleName());
            }
        }
    }
}
