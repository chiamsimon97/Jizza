package com.jizza.engine.knowledge.memory;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.util.Locale;
import java.util.Set;
import java.time.Duration;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;

/**
 * Pulls the readable text out of an uploaded file so its agent can search it.
 *
 * <p>Plain-text formats are decoded as UTF-8, PDFs go through PDFBox, and Word, Excel and
 * PowerPoint files (.docx, .xlsx, .pptx) are read from their XML. Anything else (images, the older
 * .doc and .xls formats) yields nothing: the agent keeps the file, it just cannot read inside it.
 * Extraction never fails an upload; an unreadable file is stored without text.
 */
final class TextExtractor {

  /** Enough for a long document; beyond this the agent gets the start of it. */
  static final int MAX_CHARS = 200_000;
  /** A PDF is read up to this many pages; the rest of a longer one is left out. */
  static final int MAX_PDF_PAGES = Integer.getInteger("jizza.knowledge.pdf.max-pages", 500);
  /** Reading a PDF's text stops after this long; what was read by then is kept. */
  static final Duration PDF_TIME = Duration.ofSeconds(Long.getLong("jizza.knowledge.pdf.max-seconds", 20));

  private static final Set<String> TEXT_TYPES = Set.of(
      "application/json", "application/xml", "application/x-yaml", "application/yaml");
  private static final Set<String> TEXT_EXTENSIONS = Set.of(
      "txt", "md", "markdown", "csv", "tsv", "json", "xml", "yaml", "yml", "log");

  static final String DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
  static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
  static final String PPTX = "application/vnd.openxmlformats-officedocument.presentationml.presentation";

  private TextExtractor() {}

  static String extract(String filename, String contentType, byte[] bytes) {
    String type = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
    String extension = extensionOf(filename);
    String text = null;
    if (type.equals("application/pdf") || extension.equals("pdf")) {
      text = pdf(bytes);
    } else if (extension.equals("docx") || type.equals(DOCX)) {
      text = OfficeText.docx(bytes);
    } else if (extension.equals("xlsx") || type.equals(XLSX)) {
      text = OfficeText.xlsx(bytes);
    } else if (extension.equals("pptx") || type.equals(PPTX)) {
      text = OfficeText.pptx(bytes);
    } else if (type.startsWith("text/") || TEXT_TYPES.contains(type)
        || TEXT_EXTENSIONS.contains(extension)) {
      text = utf8(bytes);
    }
    if (text == null) return "";
    text = text.strip();
    return text.length() > MAX_CHARS ? text.substring(0, MAX_CHARS) : text;
  }

  private static String pdf(byte[] bytes) {
    return pdf(bytes, MAX_PDF_PAGES, PDF_TIME);
  }

  /**
   * A PDF's text, with limits: its decoded streams are cached in a temporary file rather than
   * the heap, at most {@code maxPages} pages are read, and reading stops once {@code time} has
   * passed (keeping the pages read so far).
   */
  static String pdf(byte[] bytes, int maxPages, Duration time) {
    try (PDDocument document = Loader.loadPDF(new RandomAccessReadBuffer(bytes), "", null, null,
        IOUtils.createTempFileOnlyStreamCache())) {
      Bounded stripper = new Bounded(System.nanoTime() + time.toNanos());
      stripper.setEndPage(Math.min(document.getNumberOfPages(), Math.max(0, maxPages)));
      try {
        return stripper.getText(document);
      } catch (OutOfTime e) {
        return stripper.soFar();
      }
    } catch (IOException | RuntimeException e) {
      // Encrypted or damaged PDFs are kept as files the agent cannot read.
      return null;
    }
  }

  private static final class OutOfTime extends IOException {
    OutOfTime() {
      super("PDF text extraction took too long");
    }
  }

  /** Stops at the deadline or once it holds enough text, checked page by page. */
  private static final class Bounded extends PDFTextStripper {
    private final long deadline;
    private final java.io.StringWriter out = new java.io.StringWriter();

    Bounded(long deadline) {
      this.deadline = deadline;
    }

    @Override
    public String getText(PDDocument doc) throws IOException {
      writeText(doc, out);
      return out.toString();
    }

    String soFar() {
      return out.toString();
    }

    @Override
    protected void startPage(PDPage page) throws IOException {
      if (System.nanoTime() > deadline || out.getBuffer().length() > MAX_CHARS) throw new OutOfTime();
      super.startPage(page);
    }
  }

  /** Strict decoding, so a binary file mislabelled as text is not indexed as garbage. */
  private static String utf8(byte[] bytes) {
    try {
      return StandardCharsets.UTF_8.newDecoder()
          .onMalformedInput(CodingErrorAction.REPORT)
          .onUnmappableCharacter(CodingErrorAction.REPORT)
          .decode(ByteBuffer.wrap(bytes))
          .toString();
    } catch (CharacterCodingException e) {
      return null;
    }
  }

  private static String extensionOf(String filename) {
    if (filename == null) return "";
    int dot = filename.lastIndexOf('.');
    return dot < 0 ? "" : filename.substring(dot + 1).toLowerCase(Locale.ROOT);
  }
}
