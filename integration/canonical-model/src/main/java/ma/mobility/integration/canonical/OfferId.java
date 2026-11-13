package ma.mobility.integration.canonical;

import java.util.Objects;

/**
 * Identifiant canonique d'une offre : {@code <MODE>:<identifiant opérateur>},
 * par exemple {@code RAIL:RAIL-CAS-RAB-0730} ou {@code AIR:AIR-RBA-ORY-1200}.
 *
 * <p>Le préfixe rend l'identifiant globalement unique et auto-routable :
 * le client n'a jamais à savoir quel protocole se cache derrière l'offre.</p>
 */
public record OfferId(TransportMode mode, String operatorRef) {

    public static final char SEPARATOR = ':';

    public OfferId {
        Objects.requireNonNull(mode, "mode");
        if (operatorRef == null || operatorRef.isBlank()) {
            throw new IllegalArgumentException("Référence opérateur vide");
        }
    }

    public static OfferId of(TransportMode mode, String operatorRef) {
        return new OfferId(mode, operatorRef);
    }

    /** Analyse {@code MODE:ref}. Lève {@link IllegalArgumentException} si le format est invalide. */
    public static OfferId parse(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Identifiant d'offre absent");
        }
        int idx = value.indexOf(SEPARATOR);
        if (idx <= 0 || idx == value.length() - 1) {
            throw new IllegalArgumentException(
                    "Identifiant d'offre invalide (attendu MODE:ref) : " + value);
        }
        return new OfferId(TransportMode.parse(value.substring(0, idx)), value.substring(idx + 1));
    }

    /**
     * Côté bridge : accepte l'identifiant canonique OU l'identifiant brut de l'opérateur.
     * Si un préfixe est présent, il doit correspondre au mode attendu.
     */
    public static String operatorRefFor(String value, TransportMode expected) {
        if (value != null && value.indexOf(SEPARATOR) > 0) {
            OfferId id = parse(value);
            if (id.mode() != expected) {
                throw new IllegalArgumentException(
                        "Offre " + value + " adressée au mauvais opérateur (attendu " + expected + ")");
            }
            return id.operatorRef();
        }
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Identifiant d'offre absent");
        }
        return value;
    }

    @Override
    public String toString() {
        return mode.name() + SEPARATOR + operatorRef;
    }
}
