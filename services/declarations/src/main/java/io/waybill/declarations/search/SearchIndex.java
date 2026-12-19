package io.waybill.declarations.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.SortOrder;
import co.elastic.clients.elasticsearch._types.VersionType;
import co.elastic.clients.elasticsearch._types.aggregations.StringTermsBucket;
import co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery;
import co.elastic.clients.elasticsearch._types.query_dsl.Operator;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import io.waybill.declarations.search.SearchQueue.Versioned;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** The Elasticsearch side. Everything in it can be built again from the database. */
@Component
class SearchIndex {

    private static final Logger log = LoggerFactory.getLogger(SearchIndex.class);

    /** A changed mapping needs a new name: the index is then missing, and is filled again. */
    static final String NAME = "declarations-v1";

    private static final int PAGE_SIZE = 20;

    private final ElasticsearchClient elasticsearch;

    SearchIndex(ElasticsearchClient elasticsearch) {
        this.elasticsearch = elasticsearch;
    }

    boolean isMissing() throws IOException {
        return !elasticsearch.indices().exists(i -> i.index(NAME)).value();
    }

    void create() throws IOException {
        try (var definition = new ClassPathResource("search/declarations.json").getInputStream()) {
            elasticsearch.indices().create(i -> i.index(NAME).withJson(definition));
        } catch (ElasticsearchException e) {
            // another instance was faster
            if (!"resource_already_exists_exception".equals(e.error().type())) {
                throw e;
            }
        }
    }

    /**
     * Writes all or throws. With the version of the row, Elasticsearch itself refuses anything
     * older than what it has, so batches may arrive twice and in any order.
     */
    void write(List<Versioned> batch) throws IOException {
        var request = new BulkRequest.Builder().index(NAME);
        for (var one : batch) {
            request.operations(op ->
                    op.index(i ->
                            i.id(one.declaration().id())
                                    .versionType(VersionType.External)
                                    .version(one.version())
                                    .document(one.declaration())));
        }
        for (var item : elasticsearch.bulk(request.build()).items()) {
            if (item.error() == null || item.status() == HttpStatus.CONFLICT.value()) {
                continue;
            }
            if (item.status() != HttpStatus.BAD_REQUEST.value()) {
                throw new IOException(item.error().reason());
            }
            // no retry will repair it, and the others should not wait
            log.error("Cannot index {}: {}", item.id(), item.error().reason());
        }
    }

    /** The best match first, the newest first among equals: ids are ordered by time. */
    SearchResult search(SearchRequest request) throws IOException {
        var response =
                elasticsearch.search(
                        s -> {
                            s.index(NAME)
                                    .size(PAGE_SIZE)
                                    .query(q -> q.bool(query(request)))
                                    .trackTotalHits(t -> t.enabled(true))
                                    .trackScores(true)
                                    .sort(o -> o.score(f -> f.order(SortOrder.Desc)))
                                    .sort(o -> o.field(f -> f.field("id").order(SortOrder.Desc)))
                                    .aggregations("status", a -> a.terms(t -> t.field("status")))
                                    .aggregations("lane", a -> a.terms(t -> t.field("lane")));
                            if (request.after() != null) {
                                s.searchAfter(request.after().values());
                            }
                            return s;
                        },
                        IndexedDeclaration.class);
        var hits = response.hits().hits();
        return new SearchResult(
                response.hits().total().value(),
                hits.stream().map(h -> h.source()).toList(),
                counts(response, "status"),
                counts(response, "lane"),
                hits.size() < PAGE_SIZE ? null : Cursor.of(hits.getLast().sort()).toString());
    }

    private static BoolQuery query(SearchRequest r) {
        var query = new BoolQuery.Builder();
        if (r.q() != null && !r.q().isBlank()) {
            query.must(m ->
                    m.bool(any ->
                            any.should(s ->
                                            s.match(t ->
                                                    t.field("goods")
                                                            .query(r.q())
                                                            .operator(Operator.And)
                                                            .fuzziness("AUTO")))
                                    .should(s -> s.term(t -> t.field("clientRef").value(r.q())))
                                    .should(s -> s.term(t -> t.field("traderId").value(r.q())))
                                    .should(s ->
                                            s.prefix(p -> p.field("goodsCodes").value(r.q())))));
        }
        filter(query, "status", r.status());
        filter(query, "lane", r.lane());
        filter(query, "origins", r.origin());
        filter(query, "traderId", r.trader());
        if (r.from() != null || r.to() != null) {
            query.filter(f ->
                    f.range(range ->
                            range.date(d -> {
                                d.field("lodgedAt");
                                if (r.from() != null) {
                                    d.gte(r.from().toString());
                                }
                                if (r.to() != null) {
                                    // the whole last day
                                    d.lt(r.to().plusDays(1).toString());
                                }
                                return d;
                            })));
        }
        return query.build();
    }

    private static void filter(BoolQuery.Builder query, String field, Object value) {
        if (value != null) {
            query.filter(f -> f.term(t -> t.field(field).value(value.toString())));
        }
    }

    private static Map<String, Long> counts(SearchResponse<?> response, String name) {
        return response.aggregations().get(name).sterms().buckets().array().stream()
                .collect(
                        Collectors.toMap(
                                bucket -> bucket.key().stringValue(), StringTermsBucket::docCount));
    }
}
