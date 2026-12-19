package io.waybill.declarations.document;

import io.waybill.declarations.document.Bucket.SignedUrl;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Announce a file, send it to the bucket, say that it is there. */
@RestController
@RequestMapping("/v1/declarations/{declaration}/documents")
class DocumentController {

    private static final long MAX_SIZE = 10 * 1024 * 1024;

    private final Documents documents;
    private final Bucket bucket;

    DocumentController(Documents documents, Bucket bucket) {
        this.documents = documents;
        this.bucket = bucket;
    }

    record AttachRequest(
            // no control characters and no path
            @NotNull @Pattern(regexp = "[^\\p{Cntrl}/\\\\]{1,200}") String name,
            @NotNull @Pattern(regexp = "application/pdf|image/jpeg|image/png") String type,
            @Positive @Max(MAX_SIZE) long size,
            @NotNull @Pattern(regexp = "[0-9a-f]{64}") String sha256) {}

    /** Without an upload the file is here already. */
    record Attached(Document document, SignedUrl upload) {}

    record Download(Document document, SignedUrl download) {}

    @PostMapping
    Attached attach(
            Principal trader,
            @PathVariable UUID declaration,
            @Valid @RequestBody AttachRequest request) {
        var document =
                documents.announce(
                        trader.getName(),
                        declaration,
                        request.name(),
                        request.type(),
                        request.size(),
                        request.sha256());
        return new Attached(document, document.isStored() ? null : bucket.upload(document));
    }

    /** Believes the bucket, not the caller. No transaction is open while the bucket answers. */
    @PostMapping("/{id}/complete")
    Document complete(Principal trader, @PathVariable UUID declaration, @PathVariable UUID id) {
        var document =
                documents
                        .ofTrader(trader.getName(), declaration, id)
                        .orElseThrow(DocumentController::missing);
        if (!bucket.has(document)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The file has not arrived");
        }
        if (!documents.markStored(id)) {
            throw missing();
        }
        return documents
                .stored(trader.getName(), false, declaration, id)
                .orElseThrow(DocumentController::missing);
    }

    @GetMapping
    List<Document> list(Authentication user, @PathVariable UUID declaration) {
        return documents.allStored(user.getName(), isOfficer(user), declaration);
    }

    @GetMapping("/{id}")
    Download download(Authentication user, @PathVariable UUID declaration, @PathVariable UUID id) {
        var document =
                documents
                        .stored(user.getName(), isOfficer(user), declaration, id)
                        .orElseThrow(DocumentController::missing);
        return new Download(document, bucket.download(document));
    }

    private static boolean isOfficer(Authentication user) {
        return user.getAuthorities().contains(new SimpleGrantedAuthority("ROLE_OFFICER"));
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No such document");
    }
}
