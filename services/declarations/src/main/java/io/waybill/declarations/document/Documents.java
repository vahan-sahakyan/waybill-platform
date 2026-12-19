package io.waybill.declarations.document;

import io.waybill.declarations.declaration.DeclarationService;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What the database knows about documents. Nothing here talks to the bucket. */
@Service
class Documents {

    private static final String SELECT =
            "SELECT id, declaration_id, name, type, size, sha256, stored_at FROM document ";

    private final JdbcClient jdbc;
    private final DeclarationService declarations;

    Documents(JdbcClient jdbc, DeclarationService declarations) {
        this.jdbc = jdbc;
        this.declarations = declarations;
    }

    /** Attaching the same file again returns the first document, and gives it its time back. */
    @Transactional
    public Document announce(
            String trader, UUID declaration, String name, String type, long size, String sha256) {
        declarations.requireOpen(trader, declaration);
        return jdbc.sql(
                        """
                        INSERT INTO document (id, declaration_id, name, type, size, sha256, created_at)
                        VALUES (uuidv7(), :declaration, :name, :type, :size, :sha256, :now)
                        ON CONFLICT (declaration_id, sha256) DO UPDATE SET created_at = excluded.created_at
                        RETURNING id, declaration_id, name, type, size, sha256, stored_at
                        """)
                .param("declaration", declaration)
                .param("name", name)
                .param("type", type)
                .param("size", size)
                .param("sha256", sha256)
                .param("now", now())
                .query(Document.class)
                .single();
    }

    @Transactional(readOnly = true)
    public Optional<Document> ofTrader(String trader, UUID declaration, UUID id) {
        declarations.requireReadable(trader, false, declaration);
        return find(declaration, id);
    }

    @Transactional(readOnly = true)
    public Optional<Document> stored(String user, boolean officer, UUID declaration, UUID id) {
        declarations.requireReadable(user, officer, declaration);
        return find(declaration, id).filter(Document::isStored);
    }

    @Transactional(readOnly = true)
    public List<Document> allStored(String user, boolean officer, UUID declaration) {
        declarations.requireReadable(user, officer, declaration);
        return jdbc.sql(SELECT + "WHERE declaration_id = ? AND stored_at IS NOT NULL ORDER BY id")
                .param(declaration)
                .query(Document.class)
                .list();
    }

    /** False when the document was given up in the meantime. */
    @Transactional
    public boolean markStored(UUID id) {
        return jdbc.sql("UPDATE document SET stored_at = coalesce(stored_at, ?) WHERE id = ?")
                        .params(now(), id)
                        .update()
                == 1;
    }

    /** Forgets announced files that never came. */
    @Transactional
    public List<UUID> forgetUnfinished(Duration olderThan) {
        return jdbc.sql(
                        "DELETE FROM document WHERE stored_at IS NULL AND created_at < ? RETURNING id")
                .param(now().minus(olderThan))
                .query(UUID.class)
                .list();
    }

    private Optional<Document> find(UUID declaration, UUID id) {
        return jdbc.sql(SELECT + "WHERE declaration_id = ? AND id = ?")
                .params(declaration, id)
                .query(Document.class)
                .optional();
    }

    private static OffsetDateTime now() {
        return Instant.now().atOffset(ZoneOffset.UTC);
    }
}
