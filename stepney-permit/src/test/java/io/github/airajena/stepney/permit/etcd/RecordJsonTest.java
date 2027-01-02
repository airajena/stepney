package io.github.airajena.stepney.permit.etcd;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.airajena.stepney.permit.Cover;
import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.Phase;
import io.github.airajena.stepney.permit.SharedRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RecordJsonTest {

    private static final SharedRecord RECORD =
            new SharedRecord(Phase.TO_BACKUP, 7, Cover.REJOINING, Money.ofPaise(200_000));

    @Test
    void isWrittenAsInTheInterfaceDocument() {
        assertThat(RecordJson.write(RECORD, "said \"now\"", "asha"))
                .isEqualTo(
                        "{\"phase\":\"TO_BACKUP\",\"term\":7,\"cover\":\"REJOINING\",\"ceilingPaise\":200000,\"reason\":\"said \\\"now\\\"\",\"by\":\"asha\"}");
    }

    @Test
    void comesBackAsItWas() {
        assertThat(RecordJson.read(RecordJson.write(RECORD, "", ""))).isEqualTo(RECORD);
    }

    @Test
    void aNewFieldIsNoProblem() {
        assertThat(RecordJson.read(
                        "{\"phase\":\"MAIN\",\"term\":1,\"cover\":\"COVERED\",\"ceilingPaise\":1,\"new\":true}"))
                .isEqualTo(new SharedRecord(Phase.MAIN, 1, Cover.COVERED, Money.ofPaise(1)));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "null",
                "[]",
                "{",
                "{}",
                "{\"term\":1,\"cover\":\"COVERED\",\"ceilingPaise\":1}",
                "{\"phase\":\"BOTH\",\"term\":1,\"cover\":\"COVERED\",\"ceilingPaise\":1}",
                "{\"phase\":1,\"term\":1,\"cover\":\"COVERED\",\"ceilingPaise\":1}",
                "{\"phase\":\"MAIN\",\"cover\":\"COVERED\",\"ceilingPaise\":1}",
                "{\"phase\":\"MAIN\",\"term\":\"1\",\"cover\":\"COVERED\",\"ceilingPaise\":1}",
                "{\"phase\":\"MAIN\",\"term\":1.5,\"cover\":\"COVERED\",\"ceilingPaise\":1}",
                "{\"phase\":\"MAIN\",\"term\":0,\"cover\":\"COVERED\",\"ceilingPaise\":1}",
                "{\"phase\":\"MAIN\",\"term\":1,\"cover\":null,\"ceilingPaise\":1}",
                "{\"phase\":\"MAIN\",\"term\":1,\"cover\":\"COVERED\",\"ceilingPaise\":0}",
                "{\"phase\":\"MAIN\",\"term\":1,\"cover\":\"COVERED\",\"ceilingPaise\":99999999999999999999}"
            })
    void whatMakesNoSenseGivesNoPermission(String json) {
        assertThatThrownBy(() -> RecordJson.read(json)).isInstanceOf(RecordUnavailableException.class);
    }
}
