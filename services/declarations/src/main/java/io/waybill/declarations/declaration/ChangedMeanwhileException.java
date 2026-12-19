package io.waybill.declarations.declaration;

public class ChangedMeanwhileException extends RuntimeException {

    ChangedMeanwhileException(long expected, long actual) {
        super("You have version %d, the declaration is at %d".formatted(expected, actual));
    }
}
