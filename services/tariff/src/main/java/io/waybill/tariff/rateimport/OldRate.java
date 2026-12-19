package io.waybill.tariff.rateimport;

/** A row as the old system has it: text in every column, and nobody checked any of it. */
record OldRate(long id, String code, String origin, String rate) {}
