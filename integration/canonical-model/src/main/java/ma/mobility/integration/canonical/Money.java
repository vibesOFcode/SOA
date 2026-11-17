package ma.mobility.integration.canonical;

import java.util.Objects;

/**
 * Montant en unités mineures (centimes) d'une devise ISO-4217.
 * Les deux legacy expriment leurs prix en centimes de MAD (IDL : {@code long},
 * XSD : {@code xsd:long}) : on conserve un entier pour éviter toute erreur d'arrondi.
 */
public record Money(long amountMinor, String currency) {

    public static final String MAD = "MAD";

    public Money {
        Objects.requireNonNull(currency, "currency");
        if (amountMinor < 0) {
            throw new IllegalArgumentException("Montant négatif : " + amountMinor);
        }
    }

    public static Money mad(long amountMinor) {
        return new Money(amountMinor, MAD);
    }

    public Money plus(Money other) {
        if (!currency.equals(other.currency)) {
            throw new IllegalArgumentException("Devises différentes : " + currency + " / " + other.currency);
        }
        return new Money(amountMinor + other.amountMinor, currency);
    }

    public Money times(int factor) {
        return new Money(amountMinor * factor, currency);
    }
}
