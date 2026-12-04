package com.jizza.engine.api.cato;

import java.util.List;
import java.util.UUID;

/**
 * Plain storage for Cato's Work record ({@code cato_} tables): the same owner-scoped contract as
 * Kai's and Vita's stores. Which fields a form may set is decided by the Cato use cases.
 */
public interface CatoRecords extends com.jizza.engine.api.records.OwnedRecords {

  /** Every Cato table, in export order. */
  List<String> tables();

  /** Accounts with any Cato row, for the daily reminders job. */
  List<UUID> ownersWithRecords();
}
