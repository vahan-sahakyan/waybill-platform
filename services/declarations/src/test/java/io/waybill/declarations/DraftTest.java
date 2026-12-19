package io.waybill.declarations;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;

class DraftTest extends ApiTest {

    @Autowired EntityManagerFactory entityManagers;

    @Test
    void theSameReferenceCreatesOneDeclaration() {
        var first = create("trader", "PO-1");
        var second = create("trader", "PO-1");

        assertThat(first).hasStatus(HttpStatus.CREATED);
        assertThat(second).hasStatusOk();
        assertThat(id(second)).isEqualTo(id(first));
    }

    @Test
    void theSameReferenceSentTenTimesAtOnceCreatesOneDeclaration() throws Exception {
        var ids = together(10, () -> id(create("trader", "PO-1")));

        assertThat(ids).hasSize(10).containsOnly(ids.getFirst());
        assertThat(count("SELECT count(*) FROM declaration")).isOne();
    }

    @Test
    void anEditReplacesTheLines() {
        var id = draft();
        var other = LINE.replace("coffee", "tea").replace("1000", "300");

        assertThat(edit(id, 0, LINE + "," + other)).hasStatusOk();

        var after = get("trader", "/v1/declarations/" + id);
        assertThat(ApiTest.<Double>read(after, "$.totalValue")).isEqualTo(1300);
        assertThat(ApiTest.<String>read(after, "$.lines[1].description")).isEqualTo("tea");
        assertThat(ApiTest.<Integer>read(after, "$.version")).isEqualTo(1);
    }

    @Test
    void anEditOfAnOldVersionIsRefused() {
        var id = draft();
        assertThat(edit(id, 0, LINE)).hasStatusOk();
        assertThat(edit(id, 0, LINE)).hasStatus(HttpStatus.PRECONDITION_FAILED);
    }

    @Test
    void ofTwoEditsAtOnceOnlyOneWins() throws Exception {
        var id = draft();
        var changed = LINE.replace("coffee", "tea");

        var statuses =
                together(2, () -> edit(id, 0, changed + "," + LINE).getResponse().getStatus());

        assertThat(statuses).containsExactlyInAnyOrder(200, 412);
        assertThat(count("SELECT version FROM declaration")).isOne();
    }

    @Test
    void someoneElsesDeclarationLooksMissing() {
        var id = draft();
        assertThat(get("trader2", "/v1/declarations/" + id)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(post("trader2", "/v1/declarations/" + id + "/lodge"))
                .hasStatus(HttpStatus.NOT_FOUND);
        assertThat(get("officer", "/v1/declarations/" + id)).hasStatusOk();
    }

    @Test
    void refusesABadRequestAndAStranger() {
        var noLines = "{\"clientRef\": \"PO-1\", \"lines\": []}";
        assertThat(send("trader", HttpMethod.POST, "/v1/declarations", noLines))
                .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(get("nobody", "/v1/declarations")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(post("trader", "/v1/reviews/next")).hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void aPageTakesOneQueryHoweverLongItIs() {
        for (int i = 0; i < 60; i++) {
            draft();
        }
        var statistics = entityManagers.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        statistics.clear();

        var page = get("trader", "/v1/declarations");

        assertThat(statistics.getPrepareStatementCount()).isOne();
        assertThat(ApiTest.<Integer>read(page, "$.length()")).isEqualTo(50);
        assertThat(ApiTest.<Integer>read(page, "$[0].lineCount")).isOne();
        var next =
                get("trader", "/v1/declarations?after=" + ApiTest.<String>read(page, "$[49].id"));
        assertThat(ApiTest.<Integer>read(next, "$.length()")).isEqualTo(10);
    }
}
