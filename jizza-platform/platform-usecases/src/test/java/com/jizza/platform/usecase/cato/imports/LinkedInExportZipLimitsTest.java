package com.jizza.platform.usecase.cato.imports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jizza.engine.api.error.ValidationException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

/** JZ-25: the export ZIP has a total size cap and an entry-count cap, not just a per-file cap. */
class LinkedInExportZipLimitsTest {

  private static byte[] zip(int entries, int bytesEach) throws IOException {
    ByteArrayOutputStream bos = new ByteArrayOutputStream();
    try (ZipOutputStream out = new ZipOutputStream(bos)) {
      for (int i = 0; i < entries; i++) {
        out.putNextEntry(new ZipEntry("n" + i + ".csv"));
        out.write(new byte[bytesEach]);
        out.closeEntry();
      }
    }
    return bos.toByteArray();
  }

  @Test
  void manySmallEntriesOverTheTotalCapAreRefused() throws IOException {
    // Each entry is under the per-file cap; together they pass the total.
    byte[] zip = zip(10, 1000);
    assertThatThrownBy(() -> LinkedInExport.unzip(zip, 2000, 5000, 500))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining("too much");
  }

  @Test
  void tooManyEntriesAreRefused() throws IOException {
    byte[] zip = zip(6, 1);
    assertThatThrownBy(() -> LinkedInExport.unzip(zip, 2000, 1_000_000, 5))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining("too many");
  }

  @Test
  void aZipWithinTheLimitsReads() throws IOException {
    assertThat(LinkedInExport.unzip(zip(5, 1000), 2000, 5000, 5)).hasSize(5);
  }

  @Test
  void defaultTotalCapIsWellUnderTheOldWorstCase() {
    assertThat(LinkedInExport.MAX_TOTAL_BYTES).isLessThanOrEqualTo(50L * 1024 * 1024);
  }
}
