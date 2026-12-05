package ma.mobility.integration.bridge.core;

/**
 * Refus métier de l'opérateur : plus de place, offre inconnue, maintien expiré…
 * Traduit {@code mobility::rail::NotAvailable} (CORBA) et la SOAP Fault aérienne.
 */
public class NotAvailableException extends RuntimeException {

    public NotAvailableException(String reason) {
        super(reason);
    }
}
