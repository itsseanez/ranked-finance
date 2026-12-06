package com.rankedfinance.sync;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class DuplicateItemCheckTest {

    private static final List<LinkedAccountRef> EXISTING =
            List.of(new LinkedAccountRef("ins_1", "Plaid Checking", "0000"));

    @Test
    void sameInstitutionNameAndMaskIsADuplicate() {
        assertThat(
                        DuplicateItemCheck.isDuplicate(
                                "ins_1",
                                List.of(new LinkAccount("Plaid Checking", "0000")),
                                EXISTING))
                .isTrue();
    }

    @Test
    void nameIgnoresCaseAndSpaces() {
        assertThat(
                        DuplicateItemCheck.isDuplicate(
                                "ins_1",
                                List.of(new LinkAccount("  plaid   CHECKING ", "0000")),
                                EXISTING))
                .isTrue();
    }

    @Test
    void sameMaskWithADifferentNameIsNot() {
        assertThat(
                        DuplicateItemCheck.isDuplicate(
                                "ins_1",
                                List.of(new LinkAccount("Plaid Saving", "0000")),
                                EXISTING))
                .isFalse();
    }

    @Test
    void anotherInstitutionIsNot() {
        assertThat(
                        DuplicateItemCheck.isDuplicate(
                                "ins_2",
                                List.of(new LinkAccount("Plaid Checking", "0000")),
                                EXISTING))
                .isFalse();
    }

    @Test
    void nullMasksNeverMatch() {
        List<LinkedAccountRef> noMask =
                List.of(new LinkedAccountRef("ins_1", "Plaid Checking", null));
        assertThat(
                        DuplicateItemCheck.isDuplicate(
                                "ins_1", List.of(new LinkAccount("Plaid Checking", null)), noMask))
                .isFalse();
        assertThat(
                        DuplicateItemCheck.isDuplicate(
                                "ins_1",
                                List.of(new LinkAccount("Plaid Checking", "0000")),
                                noMask))
                .isFalse();
        assertThat(
                        DuplicateItemCheck.isDuplicate(
                                "ins_1",
                                List.of(new LinkAccount("Plaid Checking", null)),
                                EXISTING))
                .isFalse();
    }
}
