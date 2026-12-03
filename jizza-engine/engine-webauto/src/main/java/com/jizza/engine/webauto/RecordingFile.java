package com.jizza.engine.webauto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.error.ValidationException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A recording file a person imports, read as one of the two kinds Jizza takes, told apart by what
 * it holds: a Jizza recording file ({@link RecordingExport}) or a Chrome DevTools Recorder
 * recording ({@link DevToolsImport}). Nothing is checked against the account here; the steps
 * still go through what every recorded step goes through before they are kept.
 */
final class RecordingFile {

  static final String FROM_JIZZA = "jizza";

  /**
   * @param from     {@code jizza} or {@code devtools}
   * @param inputs   a Jizza file's inputs by name: what the run form says about each
   * @param skipped  what the file had that is not imported, in words
   */
  record Read(String from, String name, String description, String startUrl,
              List<ObjectNode> steps, Map<String, JsonNode> inputs, List<String> skipped) {}

  private RecordingFile() {}

  static Read read(JsonNode file) {
    if (file == null || !file.isObject()) {
      throw new ValidationException("This file is not a recording: it holds no steps");
    }
    if (file.has("format")) {
      if (!RecordingExport.FORMAT.equals(file.path("format").asText())) {
        throw new ValidationException("This file is not a Jizza recording or a Chrome DevTools "
            + "Recorder recording");
      }
      if (!file.path("version").isInt() || file.get("version").asInt() != RecordingExport.VERSION) {
        throw new ValidationException("This recording file was made by a newer Jizza (format "
            + "version " + file.path("version").asText("?") + "), so it can't be imported here");
      }
      return jizza(file);
    }
    if (DevToolsImport.looksLike(file)) {
      DevToolsImport.Converted converted = DevToolsImport.convert(file);
      return new Read(DevToolsImport.FROM, converted.title(), null, converted.startUrl(),
          converted.steps(), Map.of(), converted.skipped());
    }
    throw new ValidationException("This file is not a Jizza recording or a Chrome DevTools "
        + "Recorder recording");
  }

  private static Read jizza(JsonNode file) {
    if (!file.path("steps").isArray()) {
      throw new ValidationException("This recording file has no steps");
    }
    Set<String> skipped = new LinkedHashSet<>();
    List<ObjectNode> steps = new ArrayList<>();
    for (JsonNode step : file.get("steps")) {
      if (!(step instanceof ObjectNode object) || !step.path("action").isTextual()) {
        throw new ValidationException("A step in this recording file is not one Jizza can read");
      }
      if (StepCompiler.KEEP.equals(step.path("action").asText())) {
        skipped.add(builderStep(step.path("label").asText("")));
        continue;
      }
      ObjectNode copy = object.deepCopy();
      if (!(copy.path("meta") instanceof ObjectNode)) copy.putObject("meta");
      ((ObjectNode) copy.get("meta")).put("imported", FROM_JIZZA);
      steps.add(copy);
    }
    for (JsonNode left : file.path("notExported")) {
      if (left.isTextual()) skipped.add(builderStep(left.asText()));
    }
    Map<String, JsonNode> inputs = new LinkedHashMap<>();
    for (JsonNode field : file.path("inputs")) {
      String name = field.path("name").asText("");
      if (field.isObject() && !name.isEmpty()) inputs.putIfAbsent(name, field);
    }
    return new Read(FROM_JIZZA, text(file.path("name")), text(file.path("description")),
        text(file.path("startUrl")), steps, inputs, new ArrayList<>(skipped));
  }

  private static String builderStep(String label) {
    String name = label == null ? "" : label.strip();
    if (name.length() > 80) name = name.substring(0, 80);
    return name.isEmpty() ? "A step made in the builder" : "A step made in the builder (" + name + ")";
  }

  private static String text(JsonNode node) {
    return node != null && node.isTextual() ? node.asText().strip() : null;
  }
}
