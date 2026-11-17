package ma.mobility.integration.bridge.core;

/**
 * Panne technique vers le legacy : ORB injoignable (COMM_FAILURE, TRANSIENT),
 * IOR périmé, délai dépassé, erreur HTTP/SOAP inattendue…
 */
public class OperatorUnavailableException extends RuntimeException {

    public OperatorUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }

    public OperatorUnavailableException(String message) {
        super(message);
    }
}
