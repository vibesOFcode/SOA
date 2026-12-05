package ma.mobility.integration.canonical;

import java.time.LocalDateTime;

/**
 * Offre de transport canonique — même forme quel que soit le protocole d'origine
 * ({@code mobility::rail::Trip} en IIOP, {@code air:Flight} en XML, JSON pour l'autopartage).
 *
 * @param offerId        identifiant canonique {@code MODE:ref} (voir {@link OfferId})
 * @param mode           mode de transport
 * @param operator       nom logique de l'opérateur (ex. "rail-operator")
 * @param origin         ville de départ
 * @param destination    ville d'arrivée
 * @param departure      date-heure locale de départ (ISO-8601, sans fuseau comme les legacy)
 * @param arrival        date-heure locale d'arrivée
 * @param unitPrice      prix pour UNE place
 * @param seatsAvailable places disponibles au moment de la recherche (indicatif)
 */
public record Offer(
        String offerId,
        TransportMode mode,
        String operator,
        String origin,
        String destination,
        LocalDateTime departure,
        LocalDateTime arrival,
        Money unitPrice,
        int seatsAvailable) {
}
