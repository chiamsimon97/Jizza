package com.jizza.platform.usecase.reach;

import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.reach.AppInventory;
import com.jizza.engine.api.reach.AppKeys;
import com.jizza.engine.api.reach.ReachLadder;
import com.jizza.engine.api.reach.ReachMethod;
import com.jizza.engine.api.reach.ReachPinStore;
import com.jizza.engine.api.reach.ReachPins;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The reach ladder for one person: every app their agents can reach, the ways in (MCP server, API
 * connector, recording replayed by an RPA agent), the order Jizza tries them, and the person's pin.
 *
 * <p>Nothing here changes a connector or a recording; it only reads them and keeps the pins.
 */
@Service
public class AppReachUseCase {

  /** One way into an app, as the screen and the agents see it. */
  public record Way(ReachMethod method, String kind, String ref, String name, String address,
                    boolean ready, int count, String runRef) {}

  /**
   * One app.
   *
   * @param order  the ready ways in the order Jizza tries them (a pin first; an exclusive pin alone)
   * @param chosen the way Jizza uses first; null when no way is ready
   */
  public record App(String key, String name, List<Way> ways, List<ReachMethod> order,
                    ReachMethod chosen, ReachPins.Pin pin) {}

  public record Inventory(List<App> apps, List<AppInventory.RpaAgent> rpaAgents) {}

  private final AppInventory inventory;
  private final ReachPinStore pins;

  public AppReachUseCase(AppInventory inventory, ReachPinStore pins) {
    this.inventory = inventory;
    this.pins = pins;
  }

  public Inventory list(UUID userId) {
    Map<String, ReachPins.Pin> pinned = pins.pins(userId);
    Map<String, List<Way>> byApp = new LinkedHashMap<>();
    Map<String, String> names = new LinkedHashMap<>();
    for (AppInventory.Source s : inventory.sources(userId)) {
      String key = AppKeys.of(s.address());
      if (key == null) key = AppKeys.of(s.name());
      if (key == null) continue;
      ReachMethod method = switch (s.kind()) {
        case "mcp" -> ReachMethod.MCP;
        case "api" -> ReachMethod.API;
        default -> ReachMethod.RPA;
      };
      byApp.computeIfAbsent(key, k -> new ArrayList<>()).add(new Way(method, s.kind(), s.ref(),
          s.name(), s.address(), s.ready(), s.count(), s.runRef()));
      // An API or MCP name ("Zoho CRM") reads better than a recording's ("Book a ticket").
      if (!"recording".equals(s.kind())) names.putIfAbsent(key, s.name());
    }
    List<App> apps = new ArrayList<>();
    for (var entry : byApp.entrySet()) {
      String key = entry.getKey();
      List<Way> ways = new ArrayList<>(entry.getValue());
      ways.sort(Comparator.comparingInt((Way w) -> w.method().rank()).thenComparing(Way::name));
      Set<ReachMethod> ready = EnumSet.noneOf(ReachMethod.class);
      ways.stream().filter(Way::ready).forEach(w -> ready.add(w.method()));
      ReachPins.Pin pin = pinned.get(key);
      List<ReachMethod> order = ReachLadder.order(ready, pin);
      apps.add(new App(key, names.getOrDefault(key, AppKeys.label(key)), ways, order,
          order.isEmpty() ? null : order.get(0), pin));
    }
    apps.sort(Comparator.comparing(a -> a.name().toLowerCase(Locale.ROOT)));
    return new Inventory(apps, inventory.rpaAgents(userId));
  }

  public Optional<App> app(UUID userId, String key) {
    return list(userId).apps().stream().filter(a -> a.key().equals(key)).findFirst();
  }

  /** Puts {@code method} first for the app; {@code only} also keeps the app's other ways from agents. */
  public App pin(UUID userId, String key, ReachMethod method, boolean only) {
    if (method == null) throw new ValidationException("Choose MCP, API or RPA.");
    App app = app(userId, key).orElseThrow(() -> new ValidationException("No app " + key + "."));
    boolean has = app.ways().stream().anyMatch(w -> w.method() == method);
    if (!has) {
      throw new ValidationException(app.name() + " has no " + method.label() + " way yet. Add one first.");
    }
    pins.pin(userId, key, new ReachPins.Pin(method, only));
    return app(userId, key).orElseThrow();
  }

  /** Back to the ladder order for the app. */
  public void clear(UUID userId, String key) {
    pins.clear(userId, key);
  }

  /**
   * The apps whose key or name matches {@code query}, best match first. Matching is loose: "zoho"
   * finds "Zoho CRM", "kite.zerodha.com" finds the Kite app.
   */
  public List<App> find(UUID userId, String query) {
    if (query == null || query.isBlank()) return List.of();
    String asKey = AppKeys.of(query);
    String words = query.strip().toLowerCase(Locale.ROOT);
    List<App> out = new ArrayList<>();
    for (App app : list(userId).apps()) {
      String name = app.name().toLowerCase(Locale.ROOT);
      if (app.key().equals(asKey) || name.equals(words)) out.add(0, app);
      else if (name.contains(words) || words.contains(name) || app.key().contains(words)
          || (asKey != null && app.key().contains(asKey))) out.add(app);
    }
    return out;
  }

  /** The RPA agents that could learn an app with no ready way, in plain words. */
  public static String teachHint(List<AppInventory.RpaAgent> agents) {
    List<String> kinds = new ArrayList<>();
    for (AppInventory.RpaAgent a : agents) {
      String kind = switch (a.platform()) {
        case "browser" -> "the browser extension (" + a.name() + ")";
        case "windows" -> "the Windows agent (" + a.name() + ")";
        case "macos" -> "the Mac agent (" + a.name() + ")";
        case "android", "ios" -> "the phone agent (" + a.name() + ")";
        default -> a.name();
      };
      if (!kinds.contains(kind)) kinds.add(kind);
    }
    if (kinds.isEmpty()) {
      return "No RPA agent is paired yet. Pair the browser extension or a desktop agent in Settings > Devices, then record the steps.";
    }
    return "It can be recorded with " + String.join(", ", kinds) + ".";
  }
}
