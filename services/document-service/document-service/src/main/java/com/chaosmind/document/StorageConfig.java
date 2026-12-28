package com.chaosmind.document;

import java.net.URI;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import software.amazon.awssdk.auth.credentials.*;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

@Configuration
class StorageConfig {
    @Bean
    S3Client storage(@Value("${storage.endpoint}") URI endpoint, @Value("${storage.secret}") String secret) {
        return S3Client.builder().endpointOverride(endpoint).forcePathStyle(true)
                .region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("nexus", secret)))
                .overrideConfiguration(c -> c.apiCallTimeout(Duration.ofSeconds(15)))
                .build();
    }
}
