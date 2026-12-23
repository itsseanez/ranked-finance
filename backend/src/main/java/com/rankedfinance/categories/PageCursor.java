package com.rankedfinance.categories;

import com.rankedfinance.errors.ApiException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Base64;
import java.util.UUID;

/**
 * The last row of a page: an opaque {@code date|id} cursor, base64url. A null date and id means the
 * first page.
 */
public record PageCursor(LocalDate date, UUID id) {

    /** The first page. */
    public static PageCursor first() {
        return new PageCursor(null, null);
    }

    /** field names the request parameter in the error when the text isn't a cursor. */
    public static PageCursor parse(String field, String text) {
        if (text == null || text.isBlank()) {
            return first();
        }
        try {
            String[] parts =
                    new String(Base64.getUrlDecoder().decode(text), StandardCharsets.UTF_8)
                            .split("\\|");
            return new PageCursor(LocalDate.parse(parts[0]), UUID.fromString(parts[1]));
        } catch (RuntimeException e) {
            throw ApiException.invalidField(field, "That page marker isn't valid.");
        }
    }

    public boolean isFirst() {
        return date == null;
    }

    public String encode() {
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString((date + "|" + id).getBytes(StandardCharsets.UTF_8));
    }
}
