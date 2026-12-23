package com.rankedfinance.user;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Profile photos (ADR 0031): an optional picture of you, shown as a round avatar wherever you
 * appear. You upload yours as the raw request body (not a multipart form); the browser has already
 * shrunk it to about 256x256. It's stored exactly as sent: no image library touches it on the
 * server. You and anyone you share a household with may fetch it.
 */
@RestController
@RequestMapping("/api/v1")
class PhotoController {

    /** The largest photo accepted, in bytes (512 KB); the browser sends far less. */
    static final int MAX_BYTES = 512 * 1024;

    private static final String FIELD = "photo";

    private final PhotoRepository photos;

    PhotoController(PhotoRepository photos) {
        this.photos = photos;
    }

    /**
     * Sets your photo, replacing any earlier one. The body is the image itself: JPEG, PNG or WebP,
     * at most 512 KB. The type is read from the file's first bytes, so the Content-Type header
     * doesn't matter. Anything else is 400 validation_failed naming {@code photo}. Anyone signed in
     * may, guests and people with no household included.
     */
    @PutMapping("/me/photo")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    // The body isn't a Spring @RequestBody (that would read it all, however large); this only
    // describes it in the OpenAPI spec.
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            required = true,
            content = {
                @Content(
                        mediaType = MediaType.IMAGE_JPEG_VALUE,
                        schema = @Schema(type = "string", format = "binary")),
                @Content(
                        mediaType = MediaType.IMAGE_PNG_VALUE,
                        schema = @Schema(type = "string", format = "binary")),
                @Content(
                        mediaType = "image/webp",
                        schema = @Schema(type = "string", format = "binary"))
            })
    void uploadPhoto(
            CurrentUser current,
            // Read only for the early size check; not part of the API's description.
            @Parameter(hidden = true)
                    @RequestHeader(name = HttpHeaders.CONTENT_LENGTH, required = false)
                    Long length,
            InputStream body)
            throws IOException {
        if (length != null && length > MAX_BYTES) {
            throw tooLarge();
        }
        // Reads one byte past the limit, never more, so a body without a length can't run long.
        byte[] bytes = body.readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES) {
            throw tooLarge();
        }
        String contentType =
                PhotoFormat.detect(bytes)
                        .orElseThrow(
                                () ->
                                        ApiException.invalidField(
                                                FIELD, "Choose a JPG, PNG, or WebP image."));
        photos.save(current.id(), contentType, bytes);
    }

    /** Removes your photo (initials show instead). Removing one you don't have is fine too. */
    @DeleteMapping("/me/photo")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removePhoto(CurrentUser current) {
        photos.delete(current.id());
    }

    /**
     * A person's photo, for you or someone you share a household with (current or not). Anyone
     * else, a missing person, and someone with no photo all get the same 404. Browsers may keep it
     * five minutes, then revalidate with the ETag; a changed photo has a new {@code photoVersion},
     * so the URL the frontend builds changes with it.
     */
    @GetMapping("/people/{userId}/photo")
    @ApiResponse(
            responseCode = "200",
            content = {
                @Content(
                        mediaType = MediaType.IMAGE_JPEG_VALUE,
                        schema = @Schema(type = "string", format = "binary")),
                @Content(
                        mediaType = MediaType.IMAGE_PNG_VALUE,
                        schema = @Schema(type = "string", format = "binary")),
                @Content(
                        mediaType = "image/webp",
                        schema = @Schema(type = "string", format = "binary"))
            })
    ResponseEntity<byte[]> personPhoto(CurrentUser current, @PathVariable UUID userId) {
        PhotoRepository.Photo photo =
                photos.findVisible(current.id(), userId)
                        .orElseThrow(
                                () -> new ApiException(ErrorCode.NOT_FOUND, "No photo found."));
        // Spring answers 304 by itself when the request's If-None-Match matches this ETag.
        // The frontend adds ?v=<photoVersion> to the URL, which this ignores; the ETag is the same
        // value.
        return ResponseEntity.ok()
                .eTag("\"" + PhotoVersion.of(photo.updatedAt()) + "\"")
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=300")
                // Never let a browser treat the bytes as anything but the stored image type, nor
                // run anything from them if the URL is opened directly.
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'")
                // Only this app's own pages may embed it.
                .header("Cross-Origin-Resource-Policy", "same-origin")
                .contentType(MediaType.parseMediaType(photo.contentType()))
                .body(photo.bytes());
    }

    private static ApiException tooLarge() {
        return ApiException.invalidField(FIELD, "The photo must be at most 512 KB.");
    }
}
