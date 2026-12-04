package com.jizza.platform.usecase.vita.structure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.engine.api.enums.DataClassification;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.memory.Actor;
import com.jizza.engine.api.orchestrator.UiAction;
import com.jizza.engine.api.structure.AgentStructure;
import com.jizza.engine.api.structure.ConfirmPolicy;
import com.jizza.engine.api.structure.Slot;
import com.jizza.engine.api.structure.SlotWrite;
import com.jizza.engine.api.structure.SlotWriteResult;
import com.jizza.engine.api.util.Json;
import com.jizza.platform.usecase.vita.profile.VitaProfileUseCase;
import com.jizza.platform.usecase.vita.records.VitaField;
import com.jizza.platform.usecase.vita.records.VitaTable;
import com.jizza.platform.usecase.vita.tools.VitaToolProvider;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Vita's record as slots: a health fact said anywhere in chat ("Amma's sugar was 162 after lunch")
 * becomes Vita's own form card in the chat, filled in, for the user to check and save.
 *
 * <p>Every Vita slot asks first ({@link ConfirmPolicy#ASK}). Vita's rule is that nothing the user
 * says is saved to a health record until they press Save, and the Health tab's red-flag check runs
 * on that Save. So Vita never writes here; it only prepares the card, with the same field checks as
 * {@code vita_show_form}.
 */
@Component
public class VitaStructure implements AgentStructure {

  /** Forms whose facts are about a person in the household (all but the household-wide doctor list). */
  private static final List<String> PERSON_FORMS = List.of("profile", "emergency_contact", "reading",
      "condition", "allergy", "medicine", "visit", "vaccination", "event");

  private static final Map<String, String> DESCRIPTIONS = new LinkedHashMap<>();
  static {
    DESCRIPTIONS.put("reading", "A health reading taken at a time: blood pressure, blood sugar, weight, "
        + "heart rate, SpO2 or temperature. E.g. 'My BP this morning was 150/95'.");
    DESCRIPTIONS.put("medicine", "A medicine someone takes, as the user named it, with its dose times. "
        + "E.g. 'Appa takes Telma 40 every morning'.");
    DESCRIPTIONS.put("condition", "A diagnosed condition. E.g. 'Amma has type 2 diabetes since 2015'.");
    DESCRIPTIONS.put("allergy", "An allergy. E.g. 'I am allergic to penicillin'.");
    DESCRIPTIONS.put("doctor", "A doctor, hospital, clinic, lab or pharmacy the family uses. "
        + "E.g. 'Our diabetologist is Dr Iyer at Apollo'.");
    DESCRIPTIONS.put("visit", "A doctor's visit, planned or done. E.g. 'Appa sees the cardiologist on 12 Jan'.");
    DESCRIPTIONS.put("vaccination", "A vaccine dose given or due. E.g. 'I got my flu shot today'.");
    DESCRIPTIONS.put("event", "A surgery, procedure, hospital stay, injury or fall.");
    DESCRIPTIONS.put("profile", "Blood group, height, sex at birth, date of birth, organ donor, preferred hospital.");
    DESCRIPTIONS.put("emergency_contact", "Someone to call in an emergency, with relation and phone.");
  }

  private final ObjectProvider<VitaToolProvider> tools;
  private final ObjectProvider<VitaProfileUseCase> profiles;
  private final boolean enabled;
  private final List<Slot> slots;

  public VitaStructure(ObjectProvider<VitaToolProvider> tools, ObjectProvider<VitaProfileUseCase> profiles,
                       @Value("${jizza.health.enabled:false}") boolean enabled) {
    this.tools = tools;
    this.profiles = profiles;
    this.enabled = enabled;
    List<Slot> out = new ArrayList<>();
    DESCRIPTIONS.forEach((form, description) -> out.add(new Slot("health." + form, label(form),
        description + (PERSON_FORMS.contains(form) ? " Name the person in \"about\" when it is not the user." : ""),
        fields(form), ConfirmPolicy.ASK, DataClassification.HEALTH, "/health")));
    this.slots = List.copyOf(out);
  }

  @Override public String agentKey() { return VitaToolProvider.AGENT_KEY; }
  @Override public String agentName() { return "Vita"; }
  @Override public boolean enabled() { return enabled; }

  @Override
  public String routingHint() {
    return "Health readings, medicines, lab reports, doctors and visits, allergies and conditions "
        + "are the health specialist's.";
  }

  @Override public List<Slot> slots() { return slots; }

  @Override
  public SlotWriteResult write(UUID userId, SlotWrite write, Actor actor) {
    String form = write.slotId().substring(write.slotId().indexOf('.') + 1);
    if (!DESCRIPTIONS.containsKey(form)) return SlotWriteResult.rejected("Vita keeps no " + form);
    ObjectNode values = write.values().deepCopy();
    JsonNode about = values.remove("_about");
    UUID personId = null;
    if (PERSON_FORMS.contains(form) && about != null && about.isArray() && !about.isEmpty()) {
      Optional<UUID> person = person(userId, about);
      // A fact about someone Vita does not know stays in memory; it never lands on the user's own record.
      if (person.isEmpty()) return SlotWriteResult.rejected("Not a person in Vita's household list");
      personId = person.get();
    }
    ObjectNode args = Json.obj().put("form", form);
    if (personId != null) args.put("personId", personId.toString());
    args.set("values", values);
    ArrayNode dropped = Json.mapper().createArrayNode();
    UiAction card;
    try {
      card = tools.getObject().formCard(userId, args, dropped);
    } catch (ValidationException bad) {
      return SlotWriteResult.rejected(bad.getMessage());
    }
    if (card.payload().path("values").isEmpty()) return SlotWriteResult.rejected("Nothing on the form would pass");
    return SlotWriteResult.confirm(card, label(form));
  }

  private Optional<UUID> person(UUID userId, JsonNode about) {
    var people = profiles.getObject().people(userId);
    for (JsonNode n : about) {
      String name = n.asText("").strip().toLowerCase(Locale.ROOT);
      if (name.isEmpty()) continue;
      for (var p : people) {
        if (p.displayName() != null && p.displayName().strip().toLowerCase(Locale.ROOT).equals(name)) return Optional.of(p.id());
        if (p.kind() != null && p.kind().toLowerCase(Locale.ROOT).equals(name)) return Optional.of(p.id());
      }
    }
    return Optional.empty();
  }

  /** Vita never writes from chat, so there is nothing to undo. */
  @Override
  public void undo(UUID userId, String recordRef, JsonNode before, Actor actor) {
    throw new ValidationException("Vita's records are saved from their own form, so there is nothing to undo here.");
  }

  @Override
  public Optional<String> describe(UUID userId, String recordRef) {
    return Optional.empty();
  }

  static String label(String form) {
    return switch (form) {
      case "reading" -> "Readings";
      case "medicine" -> "Medicines";
      case "condition" -> "Conditions";
      case "allergy" -> "Allergies";
      case "doctor" -> "Doctors";
      case "visit" -> "Visits";
      case "vaccination" -> "Vaccinations";
      case "event" -> "Health events";
      case "profile" -> "Health profile";
      case "emergency_contact" -> "Emergency contacts";
      default -> form;
    };
  }

  static List<Slot.Field> fields(String form) {
    List<Slot.Field> out = new ArrayList<>();
    if ("reading".equals(form)) {
      out.add(Slot.Field.required("kind", "one of bp, sugar, weight, heart_rate, spo2, temperature"));
      out.add(Slot.Field.required("value", "the number (systolic for bp)"));
      out.add(Slot.Field.of("value2", "diastolic, for bp"));
      out.add(Slot.Field.of("unit", "as said, e.g. mmHg, mg/dL, kg"));
      out.add(Slot.Field.of("context", "e.g. fasting, after a meal"));
      out.add(Slot.Field.of("takenAt", "date-time, ISO"));
      out.add(Slot.Field.of("note", "text"));
      return out;
    }
    if ("profile".equals(form)) {
      for (String f : VitaToolProvider.PROFILE_FORM) out.add(Slot.Field.of(f, "as said"));
      return out;
    }
    VitaTable t = VitaToolProvider.table(form);
    if (t == null) return out;
    for (VitaField f : t.fields.values()) {
      if (!VitaToolProvider.allowed(form, f.name())) continue;
      out.add(new Slot.Field(f.name(), hint(f), f.required()));
    }
    if ("medicine".equals(form)) {
      for (String f : VitaToolProvider.SCHEDULE_FORM) out.add(Slot.Field.of(f, "as said"));
    }
    return out;
  }

  static String hint(VitaField f) {
    return switch (f.type()) {
      case ENUM -> "one of " + String.join(", ", f.values());
      case PAST_DATE, DATE -> "YYYY-MM-DD";
      case DATETIME -> "date-time, ISO";
      case BOOL -> "true or false";
      case INT, DECIMAL -> "number";
      case PHONE -> "phone number";
      case LINES -> "list of short lines";
      default -> "text";
    };
  }
}
