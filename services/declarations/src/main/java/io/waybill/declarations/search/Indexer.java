package io.waybill.declarations.search;

import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Brings changed declarations into the index. While Elasticsearch is down they wait in the queue.
 *
 * <p>No transaction is open while Elasticsearch answers, and no lock keeps a second instance away:
 * both would write the same, and the version decides.
 */
@Component
class Indexer {

    private static final Logger log = LoggerFactory.getLogger(Indexer.class);
    private static final int BATCH = 500;

    private final SearchQueue queue;
    private final SearchIndex index;

    Indexer(SearchQueue queue, SearchIndex index) {
        this.queue = queue;
        this.index = index;
    }

    @Scheduled(
            initialDelayString = "${waybill.search.every}",
            fixedDelayString = "${waybill.search.every}")
    void run() {
        try {
            if (index.isMissing()) {
                log.info("No search index, building it from the database");
                // in this order: a crash in between fills the queue twice, not never
                queue.addAll();
                index.create();
            }
            while (indexBatch()) {}
        } catch (IOException | ElasticsearchException e) {
            log.warn("Search index waits: {}", e.getMessage());
        }
    }

    private boolean indexBatch() throws IOException {
        // the queue first, then the declarations: a change after this has an entry of its own
        var entries = queue.oldest(BATCH);
        if (entries.isEmpty()) {
            return false;
        }
        var changed = queue.read(entries);
        if (!changed.isEmpty()) {
            index.write(changed);
        }
        queue.remove(entries);
        return entries.size() == BATCH;
    }
}
