package com.rankedfinance.user;

import java.util.Optional;

/**
 * Recognises a profile photo by its first bytes (its "magic number"), never by the Content-Type
 * header or file name the browser sent, which anyone can set. Only JPEG, PNG and WebP pass; an SVG
 * (which can carry script) or anything else doesn't.
 */
final class PhotoFormat {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] RIFF = {'R', 'I', 'F', 'F'};
    private static final byte[] WEBP = {'W', 'E', 'B', 'P'};

    private PhotoFormat() {}

    /** The image's media type ("image/png", "image/jpeg" or "image/webp"), or empty. */
    static Optional<String> detect(byte[] bytes) {
        if (startsWith(bytes, 0, PNG)) {
            return Optional.of("image/png");
        }
        if (startsWith(bytes, 0, JPEG)) {
            return Optional.of("image/jpeg");
        }
        // RIFF, a 4-byte size, then the format: WEBP (a WAV file says WAVE there).
        if (startsWith(bytes, 0, RIFF) && startsWith(bytes, 8, WEBP)) {
            return Optional.of("image/webp");
        }
        return Optional.empty();
    }

    private static boolean startsWith(byte[] bytes, int offset, byte[] prefix) {
        if (bytes.length < offset + prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (bytes[offset + i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }
}
