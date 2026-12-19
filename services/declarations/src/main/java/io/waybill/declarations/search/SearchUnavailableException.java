package io.waybill.declarations.search;

public class SearchUnavailableException extends RuntimeException {

    SearchUnavailableException(Throwable cause) {
        super("Search is not available, try again shortly", cause);
    }
}
