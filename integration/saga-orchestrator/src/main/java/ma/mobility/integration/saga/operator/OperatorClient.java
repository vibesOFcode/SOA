package ma.mobility.integration.saga.operator;

import ma.mobility.integration.canonical.Holds.CancelResponse;
import ma.mobility.integration.canonical.Holds.ConfirmResponse;
import ma.mobility.integration.canonical.Holds.HoldResponse;
import ma.mobility.integration.canonical.Offer;
import ma.mobility.integration.canonical.TransportMode;

import java.time.LocalDate;
import java.util.List;

/**
 * Client UNIQUE vers les trois opérateurs : grâce au contrat canonique, la saga
 * ne sait pas que le rail parle IIOP, l'aérien XML et l'autopartage JSON.
 *
 * <p>Erreurs : {@link OperatorBusinessException} (refus métier, ne pas rejouer) ou
 * {@link OperatorTechnicalException} (panne, délai, circuit ouvert).</p>
 */
public interface OperatorClient {

    boolean isEnabled(TransportMode mode);

    List<Offer> search(TransportMode mode, String origin, String destination, LocalDate date);

    /** @param idempotencyKey clé stable : un rejeu ne crée pas de second maintien */
    HoldResponse hold(TransportMode mode, String offerId, int seats, String idempotencyKey);

    ConfirmResponse confirm(TransportMode mode, String holdId);

    CancelResponse cancel(TransportMode mode, String reference);
}
