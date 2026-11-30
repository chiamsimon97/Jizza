package com.jizza.engine.api.blueprint;

import java.util.List;

/**
 * A field of a start form or a contract: a lower-case key (unique in the blueprint version), a label,
 * a type, whether it is required, whether it is sensitive (never written to logs or notifications)
 * and whether, for a person field, the job is about that person. {@code onlyStages} names the stage
 * ids whose holders may see the field (spec 2.5 rule 6); empty means everyone with the job.
 */
public record Field(String key, String label, FieldType type, boolean required, boolean sensitive,
                    boolean subject, List<String> choices, List<String> onlyStages) {

  public Field {
    choices = choices == null ? List.of() : List.copyOf(choices);
    onlyStages = onlyStages == null ? List.of() : List.copyOf(onlyStages);
  }

  public static Field of(String key, String label, FieldType type, boolean required) {
    return new Field(key, label, type, required, false, false, List.of(), List.of());
  }
}
