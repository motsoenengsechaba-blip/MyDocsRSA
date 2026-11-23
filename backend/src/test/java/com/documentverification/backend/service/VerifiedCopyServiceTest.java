package com.documentverification.backend.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.web.server.ResponseStatusException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.text.PDFTextStripper;
import com.documentverification.backend.entity.*;
import com.documentverification.backend.repository.*;

class VerifiedCopyServiceTest {
    final DigitalCredentialRepository credentials = mock(DigitalCredentialRepository.class);
    final CertificationRequestRepository requests = mock(CertificationRequestRepository.class);
    final UserRepository users = mock(UserRepository.class);
    final DocumentService documents = mock(DocumentService.class);
    final VerifiedCopyService service = new VerifiedCopyService(credentials, requests, users, documents, "");
    final User user = mock(User.class);
    final Document document = mock(Document.class);
    final DigitalCredential credential = new DigitalCredential();

    @BeforeEach void prepare() throws Exception {
        when(user.getId()).thenReturn(7L);
        when(users.findByEmail("owner@example.com")).thenReturn(Optional.of(user));
        when(document.getId()).thenReturn(9L);
        when(document.getUser()).thenReturn(user);
        when(document.getOriginalFileName()).thenReturn("original.pdf");
        when(documents.getDocumentById(9L)).thenReturn(document);
        credential.setUser(user);
        credential.setDocument(document);
        credential.setVerificationCode(UUID.randomUUID().toString());
        credential.setStatus(CredentialStatus.ACTIVE);
        credential.setIssuedAt(LocalDateTime.now());
        credential.setValidUntil(LocalDateTime.now().plusMonths(3));
        when(credentials.findByDocument(document)).thenReturn(Optional.of(credential));
        CertificationRequest review = new CertificationRequest();
        review.setDocument(document);
        review.setStatus(CertificationRequestStatus.APPROVED);
        review.setReviewedById(2L);
        when(requests.findByUserOrderByCreatedAtDesc(user)).thenReturn(List.of(review));
        try (PDDocument pdf = new PDDocument()) {
            pdf.addPage(new PDPage());
            PDPage rotated = new PDPage();
            rotated.setRotation(90);
            pdf.addPage(rotated);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            pdf.save(bytes);
            when(documents.downloadDocument(9L)).thenReturn(new ByteArrayResource(bytes.toByteArray()));
        }
    }

    @Test void stampsEveryPdfPageWithoutExtraEvidencePage() throws Exception {
        try (PDDocument pdf = Loader.loadPDF(service.download(9L, "owner@example.com"))) {
            assertEquals(2, pdf.getNumberOfPages());
            String text = new PDFTextStripper().getText(pdf);
            assertEquals(2, text.split("VERIFIED THROUGH MyDocs RSA", -1).length - 1);
            assertTrue(text.contains(credential.getVerificationCode()));
            assertTrue(text.contains("Officer ID: 2"));
            assertFalse(text.contains("MyDocs RSA verification evidence"));
        }
    }

    @Test void convertsImageToStampedPdf() throws Exception {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(30, 60,
                java.awt.image.BufferedImage.TYPE_INT_RGB), "png", png);
        when(document.getOriginalFileName()).thenReturn("photo.png");
        when(documents.downloadDocument(9L)).thenReturn(new ByteArrayResource(png.toByteArray()));
        try (PDDocument pdf = Loader.loadPDF(service.download(9L, "owner@example.com"))) {
            assertEquals(1, pdf.getNumberOfPages());
        }
    }

    @Test void deniesOtherOwnersBeforeReadingFile() {
        User other = mock(User.class);
        when(other.getId()).thenReturn(99L);
        when(document.getUser()).thenReturn(other);
        assertThrows(ResponseStatusException.class, () -> service.download(9L, "owner@example.com"));
        verify(documents, never()).downloadDocument(anyLong());
    }

    @Test void deniesRevokedAndExpiredCredentials() {
        credential.setStatus(CredentialStatus.REVOKED);
        assertThrows(ResponseStatusException.class, () -> service.download(9L, "owner@example.com"));
        credential.setStatus(CredentialStatus.ACTIVE);
        credential.setValidUntil(LocalDateTime.now().minusSeconds(1));
        assertEquals("EXPIRED", service.status(credential));
        assertThrows(ResponseStatusException.class, () -> service.download(9L, "owner@example.com"));
        verify(documents, never()).downloadDocument(anyLong());
    }

    @Test void refusesChangedOriginal() {
        when(document.getFileFingerprint()).thenReturn("different-hash");
        assertThrows(ResponseStatusException.class, () -> service.download(9L, "owner@example.com"));
    }
}
