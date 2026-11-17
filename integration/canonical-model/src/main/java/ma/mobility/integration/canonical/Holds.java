package ma.mobility.integration.canonical;

import java.time.Instant;

/**
 * Messages canoniques du cycle de réservation {@code hold -> confirm / cancel},
 * identiques pour les trois opérateurs.
 */
public final class Holds {

    private Holds() {
    }

    /** Demande de maintien : {@code offerId} canonique ({@code MODE:ref}) ou brut. */
    public record HoldRequest(String offerId, int seats) {
    }

    /**
     * Maintien obtenu.
     *
     * @param expiresAt estimation de l'expiration (le legacy ne la renvoie pas :
     *                  le bridge l'estime à partir de la durée documentée, 10 min)
     */
    public record HoldResponse(String holdId, String offerId, TransportMode mode, int seats, Instant expiresAt) {
    }

    /** Réservation ferme obtenue à partir d'un maintien. */
    public record ConfirmResponse(String holdId, String bookingRef, TransportMode mode) {
    }

    /** Résultat d'une annulation (toujours un succès : l'opération est idempotente). */
    public record CancelResponse(String reference, TransportMode mode, CancelStatus status) {
    }

    public enum CancelStatus {
        /** Un maintien non confirmé a été libéré. */
        HOLD_RELEASED,
        /** Une réservation ferme a été annulée. */
        BOOKING_CANCELLED,
        /** Rien à annuler (déjà annulé, expiré ou inconnu) — ce n'est pas une erreur. */
        NOTHING_TO_CANCEL,
        /** L'opérateur ne précise pas ce qui a été fait (cas du CORBA : {@code void}). */
        ACKNOWLEDGED
    }
}
