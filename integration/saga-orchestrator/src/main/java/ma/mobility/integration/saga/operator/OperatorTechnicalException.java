package ma.mobility.integration.saga.operator;

import ma.mobility.integration.canonical.TransportMode;

/**
 * Panne technique : bridge injoignable, legacy en panne (503), délai dépassé,
 * circuit breaker ouvert. L'issue de l'opération distante est INCERTAINE.
 */
public class OperatorTechnicalException extends RuntimeException {

    private final TransportMode mode;

    public OperatorTechnicalException(TransportMode mode, String message, Throwable cause) {
        super(message, cause);
        this.mode = mode;
    }

    public TransportMode mode() {
        return mode;
    }
}
