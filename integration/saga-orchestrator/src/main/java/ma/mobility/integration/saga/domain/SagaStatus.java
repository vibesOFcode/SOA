package ma.mobility.integration.saga.domain;

/**
 * Cycle de vie d'une réservation multimodale (journal de saga).
 *
 * <pre>
 *  STARTED -> HOLDING -> CONFIRMING -> CONFIRMED -> CANCELLING -> CANCELLED
 *                \            \
 *                 +-----------+--> COMPENSATING -> COMPENSATED
 * </pre>
 * {@code COMPENSATING} et {@code CANCELLING} sont repris périodiquement tant qu'une
 * annulation n'a pas abouti (pannes) : les {@code cancel} étant idempotents, le rejeu est sûr.
 */
public enum SagaStatus {
    STARTED,
    HOLDING,
    CONFIRMING,
    /** Tous les opérateurs ont confirmé : dossier de voyage cohérent. */
    CONFIRMED,
    /** Échec : annulation des étapes engagées en cours (ou en attente de reprise). */
    COMPENSATING,
    /** Échec compensé : plus rien n'est engagé chez aucun opérateur. */
    COMPENSATED,
    /** Annulation demandée par le voyageur après confirmation. */
    CANCELLING,
    CANCELLED;

    public boolean isTerminal() {
        return this == CONFIRMED || this == COMPENSATED || this == CANCELLED;
    }
}
