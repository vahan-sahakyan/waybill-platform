package io.waybill.declarations.search;

import static org.assertj.core.api.Assertions.assertThat;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import io.waybill.declarations.ApiTest;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.testcontainers.elasticsearch.ElasticsearchContainer;

/** Search with a real Elasticsearch. The indexer runs when a test calls it. */
@Import(SearchTest.Elasticsearch.class)
class SearchTest extends ApiTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class Elasticsearch {

        @Bean
        @ServiceConnection
        ElasticsearchContainer elasticsearch() {
            return new ElasticsearchContainer("docker.elastic.co/elasticsearch/elasticsearch:9.5.7")
                    .withEnv("xpack.security.enabled", "false")
                    .withEnv("action.auto_create_index", "false")
                    .withEnv("ES_JAVA_OPTS", "-Xms512m -Xmx512m");
        }
    }

    @Autowired Indexer indexer;
    @Autowired SearchIndex index;
    @Autowired ElasticsearchClient elasticsearch;
    @Autowired ElasticsearchContainer container;

    @BeforeEach
    void emptyIndex() throws Exception {
        elasticsearch.indices().delete(d -> d.index(SearchIndex.NAME).ignoreUnavailable(true));
        indexer.run();
    }

    @ParameterizedTest
    @CsvSource({
        "coffee, true",
        "Coffees, true",
        "cofee, true",
        "0901, true",
        "0901.21, true",
        "TRADER, true",
        "0902, false",
        "tea, false",
        "coffee tea, false"
    })
    void findsByWordsCodeOrTrader(String words, boolean found) throws Exception {
        lodged();
        catchUp();

        assertThat(total("?q=" + words)).isEqualTo(found ? 1 : 0);
    }

    @Test
    void draftsStayPrivate() throws Exception {
        draft();
        catchUp();

        assertThat(total("")).isZero();
    }

    @Test
    void filtersAndCounts() throws Exception {
        lodged();
        var taken = underReview();
        catchUp();

        assertThat(total("?status=LODGED")).isEqualTo(1);
        assertThat(total("?lane=YELLOW&origin=BR&trader=trader")).isEqualTo(2);
        assertThat(total("?origin=AM")).isZero();
        assertThat(total("?from=2000-01-01&to=2000-01-02")).isZero();
        var all = search("");
        assertThat(ApiTest.<Integer>read(all, "$.byStatus.UNDER_REVIEW")).isEqualTo(1);
        assertThat(ApiTest.<List<String>>read(all, "$.declarations[?(@.officer)].id"))
                .containsExactly(taken.toString());
    }

    @Test
    void anOlderVersionNeverReplacesANewerOne() throws Exception {
        var id = UUID.randomUUID();
        index.write(List.of(version(id, 5, "ASSESSED")));
        index.write(List.of(version(id, 3, "LODGED")));
        index.write(List.of(version(id, 5, "ASSESSED")));
        refresh();

        assertThat(ApiTest.<String>read(search(""), "$.declarations[0].status"))
                .isEqualTo("ASSESSED");
    }

    @Test
    void aFixMadeByHandIsFoundToo() throws Exception {
        var id = lodged();
        catchUp();
        jdbc.sql(
                        "UPDATE declaration SET client_ref = 'by-hand', version = version + 1 WHERE id = ?")
                .param(id)
                .update();
        catchUp();

        assertThat(total("?q=by-hand")).isEqualTo(1);
    }

    @Test
    @Timeout(60)
    void lodgingGoesOnWhileElasticsearchIsDown() throws Exception {
        container.getDockerClient().pauseContainerCmd(container.getContainerId()).exec();
        try {
            lodged();
            indexer.run();

            assertThat(search("")).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
            assertThat(count("SELECT count(*) FROM search_queue")).isPositive();
        } finally {
            container.getDockerClient().unpauseContainerCmd(container.getContainerId()).exec();
        }
        catchUp();

        assertThat(total("")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM search_queue")).isZero();
    }

    @Test
    void aLostIndexIsBuiltAgain() throws Exception {
        lodged();
        lodged();
        catchUp();
        elasticsearch.indices().delete(d -> d.index(SearchIndex.NAME));
        assertThat(search("")).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);

        catchUp();

        assertThat(total("")).isEqualTo(2);
    }

    @ParameterizedTest
    @CsvSource({"''", "?q=coffee"})
    void pagesShowEveryMatchOnce(String query) throws Exception {
        for (int i = 0; i < 45; i++) {
            lodged();
        }
        catchUp();

        List<String> seen = new ArrayList<>();
        String next = null;
        do {
            var after = next == null ? "" : (query.isEmpty() ? "?" : "&") + "after=" + next;
            var page = search(query + after);
            seen.addAll(read(page, "$.declarations[*].id"));
            next = read(page, "$.next");
        } while (next != null);

        assertThat(seen).hasSize(45).doesNotHaveDuplicates();
        // ids are ordered by time: the newest come first
        if (query.isEmpty()) {
            assertThat(seen).isSortedAccordingTo((a, b) -> b.compareTo(a));
        }
    }

    @Test
    void onlyOfficersSearch() {
        assertThat(get("trader", "/v1/search")).hasStatus(HttpStatus.FORBIDDEN);
    }

    @ParameterizedTest
    @CsvSource({"after=nonsense", "status=NONSENSE", "from=yesterday"})
    void nonsenseIsABadRequest(String query) {
        assertThat(search("?" + query)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    private void catchUp() throws Exception {
        indexer.run();
        refresh();
    }

    private void refresh() throws Exception {
        elasticsearch.indices().refresh(r -> r.index(SearchIndex.NAME));
    }

    private MvcTestResult search(String query) {
        return get("officer", "/v1/search" + query);
    }

    private int total(String query) {
        return read(search(query), "$.total");
    }

    private static SearchQueue.Versioned version(UUID id, long version, String status) {
        return new SearchQueue.Versioned(
                version,
                new IndexedDeclaration(
                        id.toString(),
                        "trader",
                        "ref",
                        status,
                        "GREEN",
                        null,
                        BigDecimal.TEN,
                        null,
                        Instant.now(),
                        List.of("coffee"),
                        List.of("0901.21"),
                        List.of("BR")));
    }
}
