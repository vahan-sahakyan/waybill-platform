package io.waybill.declarations.declaration;

import java.util.UUID;

public class NoSuchDeclarationException extends RuntimeException {

    public NoSuchDeclarationException(UUID id) {
        super("No declaration " + id);
    }
}
