package com.jizza.engine.api.structure;

import com.jizza.engine.api.enums.DataClassification;
import java.util.List;

/**
 * One kind of row an agent keeps, such as Cato's certifications or Vita's readings.
 *
 * @param id             {@code <agentKey>.<name>}, e.g. {@code professional.certification}
 * @param label          what the user sees, e.g. "Certifications"
 * @param description    for the model: what fits here, with one short example
 * @param fields         the values a fact may carry
 * @param confirm        {@link ConfirmPolicy#AUTO}: saved straight away with Undo;
 *                       {@link ConfirmPolicy#ASK}: a form the user saves
 * @param classification how sensitive the slot's values are
 * @param screen         the view the chip opens, as a path in the web app (e.g. {@code /career?view=skills})
 */
public record Slot(String id, String label, String description, List<Field> fields,
                   ConfirmPolicy confirm, DataClassification classification, String screen) {

  public Slot {
    fields = fields == null ? List.of() : List.copyOf(fields);
  }

  /** The agent key in front of the slot's id. */
  public String agentKey() {
    int dot = id.indexOf('.');
    return dot < 0 ? id : id.substring(0, dot);
  }

  /** A value a slot accepts. {@code hint} tells the model the format ("ISO date", "one of …"). */
  public record Field(String name, String hint, boolean required) {
    public static Field of(String name, String hint) { return new Field(name, hint, false); }
    public static Field required(String name, String hint) { return new Field(name, hint, true); }
  }
}
