package io.waybill.declarations.declaration;

public class NotYoursException extends RuntimeException {

    NotYoursException() {
        super("Another officer is reviewing this declaration");
    }
}
