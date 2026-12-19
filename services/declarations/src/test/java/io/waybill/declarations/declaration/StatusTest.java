package io.waybill.declarations.declaration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class StatusTest {

    private static final Set<String> ALLOWED =
            Set.of(
                    "DRAFT -> LODGED",
                    "DRAFT -> CANCELLED",
                    "LODGED -> UNDER_REVIEW",
                    "LODGED -> ASSESSED",
                    "UNDER_REVIEW -> ASSESSED",
                    "UNDER_REVIEW -> REJECTED",
                    "ASSESSED -> PAID",
                    "PAID -> RELEASED");

    @Test
    void onlyTheseMovesExist() {
        var moves =
                Stream.of(Status.values())
                        .flatMap(from ->
                                Stream.of(Status.values())
                                        .filter(from::canBecome)
                                        .map(to -> from + " -> " + to))
                        .collect(Collectors.toSet());
        assertThat(moves).isEqualTo(ALLOWED);
    }
}
