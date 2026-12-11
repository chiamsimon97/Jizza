package com.jizza.platform.api.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Refuses a non-file request body over a limit before anything reads it.
 *
 * <p>File uploads have their own multipart limit. Everything else on this API is JSON a person
 * typed or a workflow graph, which are far smaller; without a cap a single request could make the
 * server parse, validate and hold tens of megabytes. The answer is the same problem shape as every
 * other error.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class BodySizeLimitFilter extends OncePerRequestFilter {

  private final long maxBytes;

  public BodySizeLimitFilter(@Value("${jizza.web.max-body-bytes:2097152}") long maxBytes) {
    this.maxBytes = maxBytes;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    // Device apps upload result files as raw bodies; that route enforces its own limit.
    String path = request.getRequestURI().substring(request.getContextPath().length());
    if (path.equals("/agent/v1/files")) return true;
    String type = request.getContentType();
    return type != null && type.toLowerCase(java.util.Locale.ROOT).startsWith("multipart/");
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                  FilterChain chain) throws ServletException, IOException {
    if (request.getContentLengthLong() > maxBytes) {
      response.setStatus(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE);
      response.setContentType("application/problem+json");
      response.getWriter().write("{\"type\":\"https://jizza.local/problems/validation\","
          + "\"title\":\"Request too large\",\"status\":413,\"detail\":\"That request is too large."
          + " The limit is " + (maxBytes / 1024) + " KB.\"}");
      return;
    }
    // A chunked body declares no length, so the declared size alone cannot be trusted: the body
    // is also counted as it is read, and reading stops with an error past the limit.
    chain.doFilter(new Limited(request, maxBytes), response);
  }

  /** Thrown while reading a body that has gone past the limit. */
  public static final class TooLargeException extends IOException {
    public TooLargeException(long maxBytes) {
      super("Request body is larger than " + maxBytes + " bytes");
    }
  }

  static final class Limited extends jakarta.servlet.http.HttpServletRequestWrapper {
    private final long maxBytes;
    private jakarta.servlet.ServletInputStream stream;
    private java.io.BufferedReader reader;

    Limited(HttpServletRequest request, long maxBytes) {
      super(request);
      this.maxBytes = maxBytes;
    }

    @Override
    public jakarta.servlet.ServletInputStream getInputStream() throws IOException {
      if (stream == null) stream = new Counting(super.getInputStream(), maxBytes);
      return stream;
    }

    @Override
    public java.io.BufferedReader getReader() throws IOException {
      if (reader == null) {
        String encoding = getCharacterEncoding() == null ? "UTF-8" : getCharacterEncoding();
        reader = new java.io.BufferedReader(new java.io.InputStreamReader(getInputStream(), encoding));
      }
      return reader;
    }
  }

  static final class Counting extends jakarta.servlet.ServletInputStream {
    private final jakarta.servlet.ServletInputStream in;
    private final long maxBytes;
    private long read;

    Counting(jakarta.servlet.ServletInputStream in, long maxBytes) {
      this.in = in;
      this.maxBytes = maxBytes;
    }

    private void count(long n) throws IOException {
      if (n > 0) read += n;
      if (read > maxBytes) throw new TooLargeException(maxBytes);
    }

    @Override public int read() throws IOException {
      int b = in.read();
      if (b >= 0) count(1);
      return b;
    }

    @Override public int read(byte[] b, int off, int len) throws IOException {
      int n = in.read(b, off, len);
      count(n);
      return n;
    }

    @Override public boolean isFinished() { return in.isFinished(); }
    @Override public boolean isReady() { return in.isReady(); }
    @Override public void setReadListener(jakarta.servlet.ReadListener listener) {
      in.setReadListener(listener);
    }
  }
}
