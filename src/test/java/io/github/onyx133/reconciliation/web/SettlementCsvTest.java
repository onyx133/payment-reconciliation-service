package io.github.onyx133.reconciliation.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.onyx133.reconciliation.domain.Reconciler.Settlement;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.server.ResponseStatusException;

class SettlementCsvTest {
    private static final String HEADER = "order_reference,amount_minor,currency\r\n";

    @Test
    void acceptsBomCrLfAndQuotedFields() {
        var rows = parse("\uFEFF" + HEADER + "\"ORD-100\",12500,\"USD\"\r\n");

        assertThat(rows).containsExactly(new Settlement("ORD-100", 12500, "USD"));
    }

    @Test
    void acceptsEmptyStatementWithValidHeader() {
        assertThat(parse(HEADER)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ref,100,usd",
            "ref,-100,USD",
            "ref,+100,USD",
            "ref,100.00,USD",
            "ref,9223372036854775808,USD",
            "ref,100",
            "\"ref,100,USD",
            "ref,100,USD,unexpected"
    })
    void rejectsInvalidRows(String row) {
        assertThatThrownBy(() -> parse(HEADER + row)).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void rejectsWrongHeader() {
        assertThatThrownBy(() -> parse("order_reference,currency,amount_minor\n"))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void rejectsMalformedUtf8() {
        assertThatThrownBy(() -> SettlementCsv.parse(new byte[]{(byte) 0xc3, 0x28}))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void enforcesRecordLimit() {
        assertThatThrownBy(() -> parse(HEADER + "ref,1,USD\n".repeat(1001)))
                .hasMessageContaining("1,000");
    }

    private static List<Settlement> parse(String csv) {
        return SettlementCsv.parse(csv.getBytes(StandardCharsets.UTF_8));
    }
}
