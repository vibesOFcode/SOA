package ma.mobility.integration.saga.domain;

/** État d'une étape (un opérateur) de la saga. */
public enum LegStatus {
    PENDING,
    HELD,
    /** Refus métier au hold : rien n'est engagé. */
    HOLD_REJECTED,
    /**
     * Panne technique au hold : un maintien a PEUT-ÊTRE été créé sans qu'on connaisse
     * son holdId. Filet de sécurité : il expire seul au bout de 10 min chez l'opérateur.
     */
    HOLD_UNCERTAIN,
    CONFIRMED,
    /** Refus métier au confirm (maintien expiré…) : le maintien n'existe plus. */
    CONFIRM_REJECTED,
    /** Panne technique au confirm : la réservation a PEUT-ÊTRE été confirmée. */
    CONFIRM_UNCERTAIN,
    /** Compensé : maintien libéré. */
    RELEASED,
    /** Compensé : réservation ferme annulée. */
    CANCELLED,
    /** Rien à compenser. */
    SKIPPED;

    /** L'étape engage-t-elle (peut-être) encore l'opérateur ? */
    public boolean needsCompensation() {
        return this == HELD || this == HOLD_UNCERTAIN || this == CONFIRMED
                || this == CONFIRM_UNCERTAIN || this == CONFIRM_REJECTED;
    }
}
