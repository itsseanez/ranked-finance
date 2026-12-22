package com.rankedfinance.reports;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class ReportCsvTest {

    @Test
    void formulaCellsAreEscaped() {
        assertThat(ReportCsv.cell("=HYPERLINK(\"x\")")).isEqualTo("'=HYPERLINK(\"x\")");
        assertThat(ReportCsv.cell("+SUM(A1)")).isEqualTo("'+SUM(A1)");
        assertThat(ReportCsv.cell("-cmd")).isEqualTo("'-cmd");
        assertThat(ReportCsv.cell("@A1")).isEqualTo("'@A1");
        assertThat(ReportCsv.cell("-12.50")).isEqualTo("-12.50");
        assertThat(ReportCsv.cell("12.50")).isEqualTo("12.50");
        assertThat(ReportCsv.cell(null)).isEmpty();

        // Then RFC 4180 quoting: a cell with a quote, comma or line break is wrapped in quotes,
        // and its quotes are doubled.
        assertThat(ReportCsv.row(List.of("=HYPERLINK(\"x\")", "-12.50", "A, B", "two\nlines")))
                .isEqualTo("\"'=HYPERLINK(\"\"x\"\")\",-12.50,\"A, B\",\"two\nlines\"\r\n");
    }
}
