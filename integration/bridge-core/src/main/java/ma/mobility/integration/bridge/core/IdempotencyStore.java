package ma.mobility.integration.bridge.core;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.function.Supplier;

/**
 * Rend idempotentes des opérations qui ne le sont PAS côté legacy.
 *
 * <p>Constat (contrats + tests) : {@code hold} crée un nouveau maintien à chaque
 * appel, et un second {@code confirm} sur le même holdId échoue ({@code NotAvailable})
 * car le maintien a été consommé. Or la saga DOIT pouvoir rejouer un appel après
 * un time-out réseau. Le bridge mémorise donc le résultat :</p>
 * <ul>
 *   <li>{@code hold}    : clé = en-tête {@code Idempotency-Key} fourni par l'appelant ;</li>
 *   <li>{@code confirm} : clé naturelle = holdId.</li>
 * </ul>
 *
 * <p>Seuls les SUCCÈS sont mémorisés (une erreur peut être retentée). Les appels
 * concurrents sur une même clé sont sérialisés par Caffeine : un seul atteint le legacy.</p>
 *
 * <p>Limite assumée : stockage en mémoire, donc perdu au redémarrage du bridge.
 * La rétention couvre la fenêtre utile (durée d'un maintien + marge).</p>
 */
@Component
public class IdempotencyStore {

    private final Cache<String, Entry> cache;

    public IdempotencyStore(@Value("${bridge.idempotency.retention:PT30M}") Duration retention) {
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(retention)
                .maximumSize(100_000)
                .build();
    }

    /**
     * Exécute {@code action} une seule fois pour {@code key}.
     *
     * @param fingerprint empreinte de la requête : une même clé avec un contenu
     *                    différent est un conflit (erreur de l'appelant)
     */
    public String execute(String key, String fingerprint, Supplier<String> action) {
        Entry entry = cache.get(key, k -> new Entry(fingerprint, action.get()));
        if (!entry.fingerprint().equals(fingerprint)) {
            throw new IdempotencyConflictException(key);
        }
        return entry.result();
    }

    private record Entry(String fingerprint, String result) {
    }

    public static class IdempotencyConflictException extends RuntimeException {
        public IdempotencyConflictException(String key) {
            super("Clé d'idempotence déjà utilisée avec une requête différente : " + key);
        }
    }
}
