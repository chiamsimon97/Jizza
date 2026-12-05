package com.jizza.platform.usecase.finance.structure;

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
import com.jizza.platform.usecase.finance.records.FieldSpec;
import com.jizza.platform.usecase.finance.tools.FinanceToolProvider;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Kai's record as slots: a money fact said anywhere in chat ("I want 5 lakh for a car by 2027")
 * becomes Kai's own form card in the chat, filled in, for the user to check and save.
 *
 * <p>Every Kai slot asks first ({@link ConfirmPolicy#ASK}): each of these rows carries an amount,
 * and amounts are confirmed by the user (Chiam, 4 Dec 2026). Kai never writes here; it prepares the
 * card with the same field checks as {@code finance_show_form}.
 */
@Component
public class KaiStructure implements AgentStructure {

  private static final Map<String, String> DESCRIPTIONS = new LinkedHashMap<>();
  static {
    DESCRIPTIONS.put("goal", "Something the user is saving towards, with a target date and amount. "
        + "E.g. 'I want 5 lakh for a car by Dec 2027'.");
    DESCRIPTIONS.put("loan", "A loan the user owes: home, car, personal, education, gold, credit card. "
        + "E.g. 'My home loan EMI is 32,000 till 2041'.");
    DESCRIPTIONS.put("money_lent", "Money the user lent to someone.");
    DESCRIPTIONS.put("policy", "A life, term, vehicle or home insurance policy (not health cover).");
    DESCRIPTIONS.put("asset", "Property, gold, a vehicle or another asset the user owns, with its value.");
    DESCRIPTIONS.put("account", "A bank account, deposit or wallet. E.g. 'I have an FD of 2 lakh in SBI'.");
  }

  private final ObjectProvider<FinanceToolProvider> tools;
  private final boolean enabled;
  private final List<Slot> slots;

  public KaiStructure(ObjectProvider<FinanceToolProvider> tools,
                      @Value("${jizza.finance.enabled:false}") boolean enabled) {
    this.tools = tools;
    this.enabled = enabled;
    List<Slot> out = new ArrayList<>();
    DESCRIPTIONS.forEach((form, description) -> {
      var table = FinanceToolProvider.formTable(form);
      if (table == null) return;
      List<Slot.Field> fields = new ArrayList<>();
      for (FieldSpec f : table.fields.values()) {
        if (f.name().endsWith("PersonId") || f.name().endsWith("Id") || "colour".equals(f.name())) continue;
        fields.add(new Slot.Field(f.name(), hint(f), f.required()));
      }
      out.add(new Slot("finance." + form, table.label + "s", description, fields, ConfirmPolicy.ASK,
          DataClassification.FINANCIAL, "/money"));
    });
    this.slots = List.copyOf(out);
  }

  @Override public String agentKey() { return "finance"; }
  @Override public String agentName() { return "Kai"; }
  @Override public boolean enabled() { return enabled; }

  @Override
  public String routingHint() {
    return "Goals with an amount or date, loans, insurance, investments, accounts and budgets are the "
        + "finance specialist's.";
  }

  @Override public List<Slot> slots() { return slots; }

  @Override
  public SlotWriteResult write(UUID userId, SlotWrite write, Actor actor) {
    String form = write.slotId().substring(write.slotId().indexOf('.') + 1);
    if (!DESCRIPTIONS.containsKey(form)) return SlotWriteResult.rejected("Kai keeps no " + form);
    ObjectNode values = write.values().deepCopy();
    JsonNode about = values.remove("_about");
    // Kai's forms are the user's own; a fact about someone else stays a memory for now.
    if (about != null && about.isArray() && !about.isEmpty()) {
      return SlotWriteResult.rejected("About someone other than the user");
    }
    ObjectNode args = Json.obj().put("form", form);
    args.set("values", values);
    ArrayNode dropped = Json.mapper().createArrayNode();
    UiAction card;
    try {
      card = tools.getObject().formCard(userId, args, dropped);
    } catch (ValidationException bad) {
      return SlotWriteResult.rejected(bad.getMessage());
    }
    if (card.payload().path("values").isEmpty()) return SlotWriteResult.rejected("Nothing on the form would pass");
    var table = FinanceToolProvider.formTable(form);
    return SlotWriteResult.confirm(card, table == null ? form : table.label);
  }

  @Override
  public void undo(UUID userId, String recordRef, JsonNode before, Actor actor) {
    throw new ValidationException("Kai's records are saved from their own form, so there is nothing to undo here.");
  }

  @Override
  public Optional<String> describe(UUID userId, String recordRef) {
    return Optional.empty();
  }

  static String hint(FieldSpec f) {
    if (f.values() != null && !f.values().isEmpty()) return "one of " + String.join(", ", f.values());
    String type = f.type() == null ? "" : f.type().name();
    return switch (type) {
      case "MONEY" -> "amount in rupees, a plain number";
      case "DATE", "PAST_DATE" -> "YYYY-MM-DD";
      case "PCT" -> "percent, a number";
      case "BOOL" -> "true or false";
      case "INT", "DECIMAL" -> "number";
      default -> "text";
    };
  }
}
