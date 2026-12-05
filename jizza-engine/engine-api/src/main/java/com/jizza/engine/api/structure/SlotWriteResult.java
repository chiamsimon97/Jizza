package com.jizza.engine.api.structure;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.orchestrator.UiAction;

/**
 * What became of one fact sent to a slot.
 *
 * @param recordRef {@code <table>:<uuid>} of the row written or matched; null otherwise
 * @param summary   one line for the chip, e.g. "Certifications: AWS Solutions Architect"
 * @param before    the row's values before an {@code UPDATED} write, for Undo; null otherwise
 * @param form      the card to show when the user should save it themselves ({@code NEEDS_CONFIRM})
 * @param reason    why it was not written ({@code REJECTED})
 */
public record SlotWriteResult(Status status, String recordRef, String summary, JsonNode before,
                              UiAction form, String reason) {

  public enum Status { SAVED, UPDATED, DUPLICATE, NEEDS_CONFIRM, REJECTED }

  public static SlotWriteResult saved(String ref, String summary) {
    return new SlotWriteResult(Status.SAVED, ref, summary, null, null, null);
  }

  public static SlotWriteResult updated(String ref, String summary, JsonNode before) {
    return new SlotWriteResult(Status.UPDATED, ref, summary, before, null, null);
  }

  public static SlotWriteResult duplicate(String ref, String summary) {
    return new SlotWriteResult(Status.DUPLICATE, ref, summary, null, null, null);
  }

  public static SlotWriteResult confirm(UiAction form, String summary) {
    return new SlotWriteResult(Status.NEEDS_CONFIRM, null, summary, null, form, null);
  }

  public static SlotWriteResult rejected(String reason) {
    return new SlotWriteResult(Status.REJECTED, null, null, null, null, reason);
  }

  public boolean written() {
    return status == Status.SAVED || status == Status.UPDATED;
  }
}
