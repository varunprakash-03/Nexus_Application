package com.chaosmind.document;

import jakarta.validation.constraints.*;
import java.io.IOException;
import java.net.URI;
import java.util.*;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.*;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.exception.SdkException;

@RestController
@RequestMapping("/api/documents")
class DocumentController {
    private final Documents documents;

    DocumentController(Documents documents) {
        this.documents = documents;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<Metadata> upload(@RequestPart MultipartFile file,
            @RequestHeader(value="Idempotency-Key", required=false) UUID key,
            @RequestParam(defaultValue="PRIVATE") Documents.Visibility visibility) throws IOException {
        Metadata result = documents.upload(file, key, visibility);
        return ResponseEntity.created(URI.create("/api/documents/" + result.id())).body(result);
    }

    @GetMapping
    List<Metadata> list(@RequestParam(defaultValue = "0") @Min(0) @Max(1000000) int page,
                        @RequestParam(defaultValue="") @Size(max=150) String q,
                        @RequestParam(defaultValue="false") boolean mine) {
        return documents.list(page, q, mine);
    }

    @GetMapping("/{id}")
    Metadata metadata(@PathVariable UUID id) {
        return Metadata.from(documents.latest(id));
    }

    @PostMapping(path = "/{id}/versions", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<Metadata> append(@PathVariable UUID id, @RequestPart MultipartFile file,
            @RequestHeader(value="Idempotency-Key", required=false) UUID key) throws IOException {
        Metadata result = documents.append(id, file, key);
        return ResponseEntity.created(URI.create("/api/documents/" + id + "/versions/" + result.version()))
                .body(result);
    }

    @GetMapping("/{id}/versions")
    List<Metadata> history(@PathVariable UUID id,
                           @RequestParam(defaultValue = "0") @Min(0) @Max(1000000) int page) {
        return documents.history(id, page);
    }

    @GetMapping("/{id}/versions/{number}")
    Metadata revision(@PathVariable UUID id, @PathVariable @Min(1) int number) {
        return Metadata.from(documents.revision(id, number));
    }

    @GetMapping("/{id}/versions/{number}/download")
    ResponseEntity<byte[]> downloadRevision(@PathVariable UUID id, @PathVariable @Min(1) int number) {
        return attachment(documents.download(id, number));
    }

    @GetMapping("/{id}/download")
    ResponseEntity<byte[]> download(@PathVariable UUID id) {
        return attachment(documents.download(id));
    }

    private ResponseEntity<byte[]> attachment(Documents.Download result) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(result.filename()).build().toString())
                .body(result.bytes());
    }

    @ExceptionHandler({SdkException.class, DataAccessResourceFailureException.class,
            CannotCreateTransactionException.class})
    ProblemDetail unavailable() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "Storage unavailable");
    }
}
