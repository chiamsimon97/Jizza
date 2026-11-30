package com.jizza.engine.blueprint.templates;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.organization.TemplateCatalog;
import com.jizza.engine.api.util.Json;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * The template packs shipped in the code (spec 2.11, 5.9): reviewed JSON files under
 * {@code org-templates/}, read once at startup and never written at runtime. A malformed pack stops
 * startup, like a malformed {@code permissions.json}; {@link PackSchema} is the shape it must have.
 */
@Component
public class ClasspathTemplateCatalog implements TemplateCatalog {

  /** The packs that ship, in the order the client lists them. */
  static final List<String> KEYS = List.of("it-firm", "family");

  private final List<Pack> packs;

  public ClasspathTemplateCatalog() {
    List<Pack> loaded = new ArrayList<>();
    for (String key : KEYS) loaded.add(load(key));
    this.packs = List.copyOf(loaded);
  }

  @Override
  public List<Pack> packs() {
    return packs;
  }

  @Override
  public Optional<Pack> pack(String key) {
    return packs.stream().filter(p -> p.key().equals(key)).findFirst();
  }

  static Pack load(String key) {
    String path = "org-templates/" + key + ".json";
    try (InputStream in = ClasspathTemplateCatalog.class.getClassLoader().getResourceAsStream(path)) {
      if (in == null) throw new IllegalStateException("Template pack is missing: " + path);
      JsonNode json = Json.mapper().readTree(in);
      PackSchema.check(key, json);
      return new Pack(json.path("key").asText(), json.path("version").asInt(), json.path("plan").asText(),
          json.path("name").asText(), json.path("description").asText(""), json);
    } catch (IOException e) {
      throw new IllegalStateException("Template pack cannot be read: " + path, e);
    }
  }
}
