package com.documentverification.backend.service;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.security.MessageDigest;
import java.net.URI;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.*;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.qrcode.QRCodeWriter;
import com.documentverification.backend.entity.*;
import com.documentverification.backend.repository.*;

@Service
public class VerifiedCopyService {
    private final DigitalCredentialRepository credentials;
    private final CertificationRequestRepository requests;
    private final UserRepository users;
    private final DocumentService documents;
    private final String baseUrl;
    private static final PDType1Font FONT = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public VerifiedCopyService(DigitalCredentialRepository credentials,
            CertificationRequestRepository requests, UserRepository users, DocumentService documents,
            @Value("${app.public-base-url:}") String baseUrl) {
        this.credentials = credentials;
        this.requests = requests;
        this.users = users;
        this.documents = documents;
        this.baseUrl = baseUrl.strip().replaceAll("/+$", "");
        if (!this.baseUrl.isEmpty()) {
            URI uri = URI.create(this.baseUrl);
            if (uri.getHost() == null || !java.util.Set.of("https", "http").contains(uri.getScheme())
                    || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) {
                throw new IllegalArgumentException("app.public-base-url must be an HTTP(S) base URL");
            }
        }
    }

    public String status(DigitalCredential credential) {
        if (credential.getStatus() == CredentialStatus.ACTIVE
                && !credential.getValidUntil().isAfter(LocalDateTime.now())) return "EXPIRED";
        return credential.getStatus().name();
    }

    @Transactional(readOnly = true)
    public DigitalCredential find(String code) {
        if (code.length() > 64) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return credentials.findByVerificationCode(code)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public byte[] download(Long documentId, String email) throws IOException {
        User user = users.findByEmail(email).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        Document document = documents.getDocumentById(documentId);
        // Check ownership before reading any file bytes.
        if (!document.getUser().getId().equals(user.getId()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        DigitalCredential credential = credentials.findByDocument(document)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "This document has no verification"));
        if (!status(credential).equals("ACTIVE"))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Verification is " + status(credential).toLowerCase());
        CertificationRequest review = requests.findByUserOrderByCreatedAtDesc(user).stream()
                .filter(r -> r.getDocument().getId().equals(documentId)
                        && r.getStatus() == CertificationRequestStatus.APPROVED)
                .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Approval record is missing"));

        byte[] original = documents.downloadDocument(documentId).getContentAsByteArray();
        String hash;
        try { hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(original)); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
        if (document.getFileFingerprint() != null && !document.getFileFingerprint().equals(hash))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The stored document differs from the approved upload");

        try (PDDocument output = new PDDocument()) {
            BufferedImage qr = qr(baseUrl.isEmpty() ? credential.getVerificationCode()
                    : baseUrl + "/verify/" + credential.getVerificationCode());
            if (document.getOriginalFileName().toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")) {
                try (PDDocument input = Loader.loadPDF(original)) {
                    if (input.getNumberOfPages() == 0 || input.getNumberOfPages() > 100)
                        throw new IOException("Verified copies support PDFs containing 1 to 100 pages");
                    PDFRenderer renderer = new PDFRenderer(input);
                    for (int i = 0; i < input.getNumberOfPages(); i++) {
                        PDRectangle box = input.getPage(i).getCropBox();
                        float largest = Math.max(box.getWidth(), box.getHeight());
                        float dpi = Math.min(144, 2200 * 72 / Math.max(1, largest));
                        page(output, renderer.renderImageWithDPI(i, dpi), qr, credential, review, i + 1);
                    }
                }
            } else {
                BufferedImage image = readImage(original);
                if (image == null) throw new IOException("The uploaded image could not be read");
                page(output, image, qr, credential, review, 1);
            }
            ByteArrayOutputStream result = new ByteArrayOutputStream();
            output.save(result);
            return result.toByteArray();
        }
    }

    private void page(PDDocument pdf, BufferedImage image, BufferedImage qr,
            DigitalCredential c, CertificationRequest review, int number) throws IOException {
        PDPage page = new PDPage(PDRectangle.A4);
        pdf.addPage(page);
        try (PDPageContentStream stream = new PDPageContentStream(pdf, page)) {
            float scale = Math.min(523f / image.getWidth(), 650f / image.getHeight());
            float width = image.getWidth() * scale;
            float height = image.getHeight() * scale;
            stream.drawImage(LosslessFactory.createFromImage(pdf, image),
                    (595 - width) / 2, 170 + (650 - height) / 2, width, height);
            stream.setStrokingColor(0.05f, 0.35f, 0.25f);
            stream.addRect(26, 26, 543, 130);
            stream.stroke();
            text(stream, 38, 133, 15, "VERIFIED THROUGH MyDocs RSA");
            text(stream, 38, 111, 10, "Officer ID: " + (review.getReviewedById() == null ? "Unavailable" : review.getReviewedById()));
            text(stream, 38, 94, 10, "Issued: " + DATE.format(c.getIssuedAt()) + "    Valid until: " + DATE.format(c.getValidUntil()));
            text(stream, 38, 76, 9, "Code: " + c.getVerificationCode());
            text(stream, 38, 58, 9, "Page " + number + " | Check current status before use");
            text(stream, 38, 40, 8, "Dates use the issuing server's local time.");
            stream.drawImage(LosslessFactory.createFromImage(pdf, qr), 466, 48, 92, 92);
        }
    }

    private static BufferedImage readImage(byte[] bytes) throws IOException {
        try (var input = javax.imageio.ImageIO.createImageInputStream(new java.io.ByteArrayInputStream(bytes))) {
            var readers = javax.imageio.ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("Unsupported image");
            var reader = readers.next();
            try {
                reader.setInput(input);
                int largest = Math.max(reader.getWidth(0), reader.getHeight(0));
                int sample = Math.max(1, (int) Math.ceil(largest / 2200.0));
                var parameters = reader.getDefaultReadParam();
                parameters.setSourceSubsampling(sample, sample, 0, 0);
                return reader.read(0, parameters);
            } finally {
                reader.dispose();
            }
        }
    }

    private static void text(PDPageContentStream stream, float x, float y, int size, String value) throws IOException {
        stream.beginText();
        stream.setFont(FONT, size);
        stream.newLineAtOffset(x, y);
        stream.showText(value);
        stream.endText();
    }

    private static BufferedImage qr(String value) throws IOException {
        try {
            var bits = new QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 360, 360);
            BufferedImage result = new BufferedImage(360, 360, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < 360; y++)
                for (int x = 0; x < 360; x++) result.setRGB(x, y, bits.get(x, y) ? 0 : 0xffffff);
            return result;
        } catch (com.google.zxing.WriterException e) { throw new IOException("Could not create verification QR", e); }
    }
}
