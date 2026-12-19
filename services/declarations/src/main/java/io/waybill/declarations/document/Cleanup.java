package io.waybill.declarations.document;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.exception.SdkException;

/**
 * Removes what was announced and never finished. The row goes first: the other way round, a
 * document could be marked as stored just after its file is gone.
 */
@Component
class Cleanup {

    private static final Logger log = LoggerFactory.getLogger(Cleanup.class);

    private final Documents documents;
    private final Bucket bucket;
    private final DocumentProperties properties;

    Cleanup(Documents documents, Bucket bucket, DocumentProperties properties) {
        this.documents = documents;
        this.bucket = bucket;
        this.properties = properties;
    }

    @Scheduled(
            initialDelayString = "${waybill.documents.cleanup-every}",
            fixedDelayString = "${waybill.documents.cleanup-every}")
    void run() {
        for (var id : documents.forgetUnfinished(properties.forgetAfter())) {
            try {
                bucket.delete(id);
            } catch (SdkException e) {
                // costs storage, nothing refers to it
                log.warn("Left behind in the bucket: {}", id, e);
            }
        }
    }
}
