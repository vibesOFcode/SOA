package ma.mobility.integration.canonical;

/**
 * Codes d'erreur canoniques, portés dans le champ {@code code} des réponses
 * {@code application/problem+json} (RFC 7807) de toute la couche d'intégration.
 */
public final class ErrorCodes {

    /** Erreur MÉTIER : plus de place, trajet inconnu, maintien expiré… (HTTP 409). Ne pas rejouer. */
    public static final String NOT_AVAILABLE = "NOT_AVAILABLE";
    /** Erreur TECHNIQUE : l'opérateur legacy est injoignable ou en erreur (HTTP 503). Rejouable. */
    public static final String OPERATOR_UNAVAILABLE = "OPERATOR_UNAVAILABLE";
    /** Requête mal formée (HTTP 400). */
    public static final String INVALID_REQUEST = "INVALID_REQUEST";
    /** Ressource inconnue (HTTP 404). */
    public static final String NOT_FOUND = "NOT_FOUND";
    /** Même clé d'idempotence réutilisée avec un contenu différent (HTTP 422). */
    public static final String IDEMPOTENCY_CONFLICT = "IDEMPOTENCY_CONFLICT";

    /** En-tête HTTP standard (draft IETF) portant la clé d'idempotence. */
    public static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";

    private ErrorCodes() {
    }
}
