package com.jizza.engine.security.throttle;

import com.jizza.engine.api.error.RateLimitedException;
import com.jizza.engine.security.config.SecurityProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Sliding-window rate limit on the auth endpoints (R6). Keyed by client address <em>and</em> by
 * account, so neither a single host nor a distributed attempt against one account gets free rein.
 *
 * <p>Idle keys are swept every minute, and sooner when the map grows past {@link #MAX_KEYS}, so a
 * stream of made-up keys cannot grow memory without bound.
 */
@Component
public class LoginThrottle {

  private static final Duration WINDOW = Duration.ofMinutes(1);
  /** Keys held at once before an early sweep. */
  static final int MAX_KEYS = 100_000;

  /** The hits of one key, and how far back they count. */
  private static final class Bucket {
    final Deque<Instant> hits = new ArrayDeque<>();
    final Duration window;

    Bucket(Duration window) {
      this.window = window;
    }
  }

  private final SecurityProperties props;
  private final Clock clock;
  private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

  @Autowired
  public LoginThrottle(SecurityProperties props) {
    this(props, Clock.systemUTC());
  }

  LoginThrottle(SecurityProperties props, Clock clock) {
    this.props = props;
    this.clock = clock;
  }

  /** @throws RateLimitedException when the caller has exceeded the configured rate. */
  public void check(String key) {
    check(key, props.getLockout().getAuthRequestsPerMinute(), WINDOW);
  }

  /**
   * A limit of its own, such as authenticator codes per person.
   *
   * @throws RateLimitedException when {@code limit} hits already fall inside {@code window}
   */
  public void check(String key, int limit, Duration window) {
    if (buckets.size() >= MAX_KEYS) sweep();
    Instant now = clock.instant();
    Bucket bucket = buckets.computeIfAbsent(key, k -> new Bucket(window));
    synchronized (bucket) {
      Instant cutoff = now.minus(bucket.window);
      while (!bucket.hits.isEmpty() && bucket.hits.peekFirst().isBefore(cutoff)) {
        bucket.hits.pollFirst();
      }
      if (bucket.hits.size() >= limit) {
        throw new RateLimitedException("Too many authentication attempts; wait a minute and retry");
      }
      bucket.hits.addLast(now);
    }
  }

  public void reset(String key) {
    buckets.remove(key);
  }

  /** Housekeeping so a long-running process does not accumulate idle keys. */
  @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
  public void sweep() {
    Instant now = clock.instant();
    buckets.entrySet().removeIf(e -> {
      Bucket bucket = e.getValue();
      synchronized (bucket) {
        Instant cutoff = now.minus(bucket.window);
        while (!bucket.hits.isEmpty() && bucket.hits.peekFirst().isBefore(cutoff)) {
          bucket.hits.pollFirst();
        }
        return bucket.hits.isEmpty();
      }
    });
  }

  int size() {
    return buckets.size();
  }
}
