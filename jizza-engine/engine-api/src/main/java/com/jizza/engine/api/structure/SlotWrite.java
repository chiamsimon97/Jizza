package com.jizza.engine.api.structure;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.UUID;

/**
 * One fact headed for a slot.
 *
 * @param slotId          the slot it fits
 * @param values          the values the user stated, by field name
 * @param sentence        the fact as one standalone sentence (kept as the memory pointer)
 * @param sourceMessageId the user's message it came from, or null
 * @param force           true when the user approved it themselves (a memory review suggestion):
 *                        saved even where the slot would ask first
 */
public record SlotWrite(String slotId, ObjectNode values, String sentence, UUID sourceMessageId,
                        boolean force) {}
