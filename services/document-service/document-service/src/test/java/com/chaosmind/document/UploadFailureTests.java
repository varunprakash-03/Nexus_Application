package com.chaosmind.document;

import java.util.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UploadFailureTests {
    @org.junit.jupiter.api.BeforeEach
    void login() {
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.TestingAuthenticationToken("employee", null));
    }

    @org.junit.jupiter.api.AfterEach
    void logout() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }
    private final S3Client storage = mock(S3Client.class);
    private final Versions versions = mock(Versions.class);
    private final UploadJournal journal = mock(UploadJournal.class);
    private final Documents documents = new Documents(versions, journal, storage, "test");
    private final MockMultipartFile file = new MockMultipartFile("file", "demo.txt", "text/plain", new byte[]{1});
    private final SdkClientException outage = SdkClientException.create("test outage");

    @Test
    void journalUnavailablePreventsObjectWrite() {
        doThrow(new DataAccessResourceFailureException("offline")).when(journal).begin(anyString());
        assertThrows(DataAccessResourceFailureException.class, () -> documents.upload(file, null, Documents.Visibility.PRIVATE));
        verifyNoInteractions(storage);
    }

    @Test
    void failedPutNeverPublishes() {
        when(storage.putObject(org.mockito.ArgumentMatchers.<Consumer<PutObjectRequest.Builder>>any(),
                any(RequestBody.class))).thenThrow(outage);
        assertThrows(SdkClientException.class, () -> documents.upload(file, null, Documents.Visibility.PRIVATE));
        verify(journal).begin(anyString());
        verify(journal, never()).publish(any());
    }

    @Test
    void uncertainCommitNeverDeletesImmediately() {
        when(journal.publish(any())).thenThrow(new DataAccessResourceFailureException("lost acknowledgement"));
        assertThrows(DataAccessResourceFailureException.class, () -> documents.upload(file, null, Documents.Visibility.PRIVATE));
        verify(storage).putObject(org.mockito.ArgumentMatchers.<Consumer<PutObjectRequest.Builder>>any(),
                any(RequestBody.class));
        verifyNoMoreInteractions(storage);
    }

    @Test
    void corruptBytesNeverIncrementAccess() {
        UUID id = UUID.randomUUID();
        when(versions.findFirstByDocumentIdOrderByRevisionDesc(id)).thenReturn(Optional.of(
                new DocumentVersion("demo.txt", "text/plain", 1, "0".repeat(64))));
        when(storage.getObjectAsBytes(org.mockito.ArgumentMatchers.<Consumer<GetObjectRequest.Builder>>any()))
                .thenReturn(ResponseBytes.fromByteArray(GetObjectResponse.builder().build(), new byte[]{1}));
        var failure = assertThrows(ResponseStatusException.class, () -> documents.download(id));
        assertEquals(502, failure.getStatusCode().value());
        verify(versions, never()).countAccess(any());
    }

    @Test
    void reportOnlyAndLostClaimNeverTouchStorage() {
        when(journal.due()).thenReturn(List.of("key"));
        new UploadReconciler(journal, storage, "test", false).reconcile();
        verify(journal, never()).claim(anyString());
        new UploadReconciler(journal, storage, "test", true).reconcile();
        verify(journal).claim("key");
        verifyNoInteractions(storage);
    }

    @Test
    void failedDeleteRemainsRetryable() {
        when(journal.due()).thenReturn(List.of("key"));
        when(journal.claim("key")).thenReturn(true);
        when(storage.deleteObject(org.mockito.ArgumentMatchers.<Consumer<DeleteObjectRequest.Builder>>any()))
                .thenThrow(outage).thenReturn(DeleteObjectResponse.builder().build());
        var worker = new UploadReconciler(journal, storage, "test", true);
        worker.reconcile();
        verify(journal, never()).complete(anyString());
        worker.reconcile();
        verify(journal).complete("key");
    }
}
