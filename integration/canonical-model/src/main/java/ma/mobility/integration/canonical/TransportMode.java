package ma.mobility.integration.canonical;

import java.util.Locale;

/**
 * Mode de transport, et donc opérateur responsable de l'offre.
 * Le mode est porté par l'identifiant canonique d'offre ({@link OfferId}),
 * ce qui permet à la saga de router chaque étape vers le bon bridge.
 */
public enum TransportMode {
    RAIL,
    AIR,
    CARSHARING;

    public static TransportMode parse(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Mode de transport absent");
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Mode de transport inconnu : " + value);
        }
    }
}
