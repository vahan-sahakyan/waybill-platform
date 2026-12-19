package io.waybill.declarations.search;

import co.elastic.clients.elasticsearch._types.FieldValue;
import java.util.List;
import java.util.UUID;

/** Where a page of results ended: the last score and id. */
record Cursor(double score, UUID id) {

    static Cursor of(List<FieldValue> sort) {
        return new Cursor(number(sort.getFirst()), UUID.fromString(sort.getLast().stringValue()));
    }

    /** Spring calls this for the request parameter, a bad one is a 400. */
    public static Cursor valueOf(String text) {
        var parts = text.split("_", 2);
        if (parts.length != 2) {
            throw new IllegalArgumentException("Not a cursor: " + text);
        }
        return new Cursor(Double.parseDouble(parts[0]), UUID.fromString(parts[1]));
    }

    List<FieldValue> values() {
        return List.of(FieldValue.of(score), FieldValue.of(id.toString()));
    }

    @Override
    public String toString() {
        return score + "_" + id;
    }

    private static double number(FieldValue value) {
        return value.isLong() ? value.longValue() : value.doubleValue();
    }
}
