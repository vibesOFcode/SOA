# ADR 0003 — Saga orchestrée, journal persistant et compensation idempotente

- **Statut** : accepté
- **Contexte** : une réservation engage 2 ou 3 opérateurs, chacun localement transactionnel (ACID)
  mais sans transaction distribuée possible (pas de 2PC entre IIOP, SOAP et REST). Il faut garantir
  « tout ou rien » **à terme**.

## Décision

**Orchestration** (un pilote central, `TripBookingSaga`) plutôt que chorégraphie.

```
Phase 1  hold(1) → hold(2) → hold(3)              échec ⇒ compensation
Phase 2  confirm(1) → confirm(2) → confirm(3)     échec ⇒ compensation
Compensation : cancel des étapes engagées, en ordre inverse
```

- **Pourquoi l'orchestration** : le flux est court, séquentiel et a des compensations
  dépendantes de l'état (holdId vs bookingRef) ; un pilote unique rend l'état explicite, la
  compensation déterministe et le débogage possible. La chorégraphie disperserait cette logique
  dans trois services (dont deux legacy qui ne savent pas émettre d'événements).
- **Journal de saga** (PostgreSQL, base propre à l'orchestrateur) : chaque transition est une petite
  transaction locale ; **aucun appel distant sous transaction**.
- **Compensation adaptée à ce que l'on sait** :

| État de l'étape | Action compensatoire |
|---|---|
| `HELD` | `cancel(holdId)` |
| `CONFIRMED` | `cancel(bookingRef)` |
| `CONFIRM_REJECTED` | `cancel(holdId)` (inoffensif) |
| `CONFIRM_UNCERTAIN` (time-out) | `confirm(holdId)` rejoué (idempotent côté bridge) pour récupérer la `bookingRef`, puis `cancel` |
| `HOLD_UNCERTAIN` (time-out) | `hold` rejoué **avec la même clé** puis `cancel` ; au-delà de 10 min, rien (le maintien a expiré seul) |

- **Idempotence côté saga** : clé de hold déterministe `bookingId:étape` ; `Idempotency-Key`
  client sur `POST /trip-bookings` ; annulation rejouable.
- **Fenêtre de 10 min** : le 1er maintien fixe une échéance (TTL − 2 min de marge) ; aucun confirm
  n'est entamé après, la saga compense.
- **Reprise** (`SagaRecovery`) : toutes les 30 s, les compensations incomplètes sont rejouées
  (cancel idempotent) et les sagas figées (crash) sont compensées.
- **Codes HTTP** : 201 `CONFIRMED`, 409 `COMPENSATED`/`COMPENSATING`.

## ACID vs saga — ce qu'il faut montrer en soutenance

- Chaque opérateur garantit l'atomicité **locale** d'un hold ou d'un cancel.
- La fédération n'est cohérente qu'**à terme** : il existe des instants où le train est maintenu et
  le vol pas encore (isolation absente). Les maintiens jouent le rôle de **réservations
  sémantiques** : ils ne débitent rien et expirent seuls — c'est le filet de sécurité ultime.

## Limites assumées

- Reprise mono-instance (en multi-instances : bail/verrou par saga).
- Si la réponse d'un `confirm` est perdue **entre le bridge et le legacy**, le bridge ne peut pas
  retrouver la `bookingRef` (le contrat n'offre pas de recherche par holdId) : la réservation reste
  orpheline. Ce cas est journalisé ; seul un changement de contrat legacy le résoudrait.
- Le cache d'idempotence des bridges est en mémoire : perdu au redémarrage du bridge.
