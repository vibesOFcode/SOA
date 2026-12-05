package ma.mobility.integration.saga.operator;

import ma.mobility.integration.canonical.TransportMode;

/** Refus métier d'un opérateur (HTTP 409 NOT_AVAILABLE, 400…) : rejouer ne changera rien. */
public class OperatorBusinessException extends RuntimeException {

    private final TransportMode mode;

    public OperatorBusinessException(TransportMode mode, String message) {
        super(message);
        this.mode = mode;
    }

    public TransportMode mode() {
        return mode;
    }
}
