package com.jizza.platform.usecase.cato.imports;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jizza.platform.usecase.cato.records.CatoTable;

/** One row a reader found, before the user reviews it. */
public record ImportRow(CatoTable table, ObjectNode values) {}
