package com.jizza.platform.usecase.cato.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.cato.records.CatoRecordsUseCase;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

/** JZ-54: a Cato document's type is read from its bytes, not from what the browser declared. */
class CatoDocumentSniffTest {

  @Test
  void theBytesDecideTheType() throws Exception {
    assertThat(CatoDocumentUseCase.sniff("%PDF-1.7".getBytes(StandardCharsets.US_ASCII))).isEqualTo("application/pdf");
    assertThat(CatoDocumentUseCase.sniff(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0})).isEqualTo("image/jpeg");
    assertThat(CatoDocumentUseCase.sniff(new byte[] {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10})).isEqualTo("image/png");
    assertThat(CatoDocumentUseCase.sniff(zipWith("word/document.xml"))).endsWith("wordprocessingml.document");
    assertThat(CatoDocumentUseCase.sniff(zipWith("evil.html"))).isNull();
    assertThat(CatoDocumentUseCase.sniff("<html><script>".getBytes(StandardCharsets.US_ASCII))).isNull();
  }

  @Test
  void htmlLabelledAsAPdfIsRefused() {
    CatoRecordsUseCase records = mock(CatoRecordsUseCase.class);
    when(records.enabled()).thenReturn(true);
    CatoDocumentUseCase docs = new CatoDocumentUseCase(records, null, null, mock(AuditLog.class));
    byte[] html = "<html><script>alert(1)</script>".getBytes(StandardCharsets.US_ASCII);
    assertThatThrownBy(() -> docs.upload(UUID.randomUUID(), "cv.pdf", "application/pdf", html, Json.obj()))
        .isInstanceOf(ValidationException.class);
  }

  private static byte[] zipWith(String name) throws Exception {
    ByteArrayOutputStream bos = new ByteArrayOutputStream();
    try (ZipOutputStream out = new ZipOutputStream(bos)) {
      out.putNextEntry(new ZipEntry(name));
      out.write(1);
      out.closeEntry();
    }
    return bos.toByteArray();
  }
}
