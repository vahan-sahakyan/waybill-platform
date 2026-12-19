package io.waybill.declarations;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpStatus;

class LoginTest extends ApiTest {

    static String[] badTokens() {
        return new String[] {
            TOKENS.expired("trader", "TRADER"),
            TOKENS.forAnotherAudience("trader", "TRADER"),
            TOKENS.fromAnotherIssuer("trader", "TRADER"),
            TOKENS.forged("trader", "TRADER"),
            "not-a-token",
        };
    }

    @ParameterizedTest
    @MethodSource("badTokens")
    void aBadTokenIsRefused(String token) {
        assertThat(
                        mvc.get()
                                .uri("/v1/declarations")
                                .headers(h -> h.setBearerAuth(token))
                                .exchange())
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void noTokenIsRefused() {
        assertThat(mvc.get().uri("/v1/declarations").exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void theRoleInTheTokenDecides() {
        assertThat(post("trader", "/v1/reviews/next")).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(create("officer", "ref")).hasStatus(HttpStatus.FORBIDDEN);
    }
}
