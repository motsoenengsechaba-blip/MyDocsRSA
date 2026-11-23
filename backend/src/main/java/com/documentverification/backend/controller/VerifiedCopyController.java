package com.documentverification.backend.controller;

import java.io.IOException;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import com.documentverification.backend.service.VerifiedCopyService;

@RestController
public class VerifiedCopyController {
    private final VerifiedCopyService copies;

    public VerifiedCopyController(VerifiedCopyService copies) { this.copies = copies; }

    @GetMapping("/api/documents/{id}/verified-copy")
    public ResponseEntity<?> download(@PathVariable Long id, Authentication authentication) {
        try {
            byte[] pdf = copies.download(id, authentication.getName());
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                    .cacheControl(CacheControl.noStore())
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"MyDocsRSA-verified-" + id + ".pdf\"")
                    .body(pdf);
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(java.util.Map.of("message",
                    e.getReason() == null ? "Verified copy unavailable" : e.getReason()));
        } catch (IOException e) {
            return ResponseEntity.unprocessableEntity().body(java.util.Map.of("message",
                    "Could not generate this PDF. The original may be missing, encrypted, damaged or too large."));
        }
    }

    @GetMapping(value = "/verify/{code}", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> verify(@PathVariable String code) {
        try {
            var credential = copies.find(code);
            String status = copies.status(credential);
            return page(HttpStatus.OK, "Verification " + status,
                    "Code: " + org.springframework.web.util.HtmlUtils.htmlEscape(credential.getVerificationCode())
                    + ". Current record status: " + status + ". Valid until " + credential.getValidUntil()
                    + " (issuing server time). Compare the verification code with the document.");
        } catch (ResponseStatusException e) {
            return page(HttpStatus.NOT_FOUND, "Record not found", "This verification code is unknown.");
        }
    }

    private ResponseEntity<String> page(HttpStatus status, String title, String detail) {
        // Only server-controlled status and timestamps are rendered. No user names or file data are public.
        String html = "<!doctype html><html lang=\"en\"><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<title>MyDocs RSA verification</title><body><main><h1>" + title + "</h1><p>"
                + detail + "</p><p>A matching record does not prove that a copy has not been altered.</p>"
                + "</main></body></html>";
        return ResponseEntity.status(status).contentType(MediaType.TEXT_HTML)
                .cacheControl(CacheControl.noStore())
                .header("X-Robots-Tag", "noindex, nofollow")
                .header("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'")
                .header("Referrer-Policy", "no-referrer").body(html);
    }
}
