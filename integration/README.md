# Couche d'intégration — plateforme de mobilité multimodale

Cette couche fédère les deux systèmes legacy **sans les modifier** et ajoute un opérateur d'autopartage REST :
- **Modèle canonique** : le format pivot commun.
- **Bridges de protocole** : CORBA↔REST et SOAP↔REST.
- **Autopartage** : opérateur REST natif, avec inventaire et cycle de réservation.
- **Orchestrateur de saga** : réservation tout-ou-rien, avec compensation.
- **Registre des contrats** : les contrats publiés par la couche.

```
                                     ┌──────────────── couche d'intégration ────────────────┐
 client ──REST──▶ API Gateway / BFF ──REST──▶ saga-orchestrator ──REST canonique──▶ rail-bridge ──IIOP──▶ rail (CORBA, fourni)
                             │  recherche agrégée              ├──▶ air-bridge  ──SOAP──▶ air  (SOAP, fourni)
                             │  saga hold/confirm/cancel       └──▶ carsharing-service (REST natif)
                             ├── PostgreSQL (journal de saga + outbox)
                             └── outbox ──▶ Kafka  mobility.saga.events ──▶ notification-service
                     traces OTLP de tous les services ──▶ Jaeger
```

| Module | Rôle | Port hôte |
|---|---|---|
| `canonical-model` | `Offer`, `Money`, `OfferId` (`MODE:ref`), messages `hold/confirm/cancel`, codes d'erreur. Aucune dépendance technique. | — |
| `bridge-core` | API REST canonique commune à tous les bridges, idempotence, mapping d'erreurs, spans. | — |
| `rail-bridge` | Bridge **CORBA ↔ REST** (JacORB, stubs générés depuis `rail.idl` fourni). | 8091 |
| `air-bridge` | Bridge **SOAP ↔ REST** (Spring WS, JAXB généré depuis `air.xsd` fourni). | 8092 |
| `carsharing-service` | Opérateur REST natif, contrat canonique, maintiens de 10 min. | 8093 |
| `saga-orchestrator` | Recherche agrégée parallèle + **saga** hold → confirm → compensation, outbox Kafka, circuit breakers. | 8090 |
| `api-gateway` | Porte d’entrée REST/BFF : route les recherches, réservations et annulations vers l’orchestrateur. | 8094 |
| `notification-service` | Consomme les événements saga, déduplique par `eventId` et expose la boîte de notifications. | 8095 |
| `contracts/` | **Registre** : `operator-api.yaml` (OpenAPI) et `saga-events.asyncapi.yaml`. | — |

Infrastructure démarrée avec la couche : Kafka 4.2 en mode KRaft (`localhost:29092`), PostgreSQL (base de la saga) et Jaeger (<http://localhost:16686>).

## Démarrer

À la racine du dépôt (le `docker-compose.yml` racine inclut `integration/docker-compose.yml`) :

```bash
docker compose up --build        # legacy + couche d'intégration
./integration/demo/demo.sh       # scénario de démonstration rejouable
```

Le premier build Maven dans Docker télécharge les dépendances et prend quelques minutes.

### Sans Docker (développement)

```bash
cd integration
mvn clean install                # build + 40 tests (dont un vrai aller-retour IIOP)
```

Le rail-bridge doit tourner dans le réseau Docker, car l'IOR annonce `rail:1050`. Pour le lancer sur l'hôte, démarrez le serveur rail avec `CORBA_ADVERTISED_HOST=localhost` (voir `docs/01-demarrage.md` du kit).

## API Gateway / BFF (`http://localhost:8094`)

La Gateway est la porte d’entrée recommandée pour les clients. Elle conserve les mêmes routes que l’orchestrateur, masque les services internes et transmet `Idempotency-Key` lors d’une réservation.

| Méthode | Chemin public | Cible |
|---|---|---|
| `GET` | `/api/v1/offers` | `saga-orchestrator/api/v1/offers` |
| `POST` | `/api/v1/trip-bookings` | `saga-orchestrator/api/v1/trip-bookings` |
| `GET` | `/api/v1/trip-bookings/{id}` | `saga-orchestrator/api/v1/trip-bookings/{id}` |
| `POST` | `/api/v1/trip-bookings/{id}/cancellation` | `saga-orchestrator/api/v1/trip-bookings/{id}/cancellation` |
| `GET` | `/api/v1/notifications` | `notification-service/api/v1/notifications` |
| `GET` | `/api/v1/notifications/travellers/{travellerId}` | `notification-service/api/v1/notifications/travellers/{travellerId}` |

## API de l'orchestrateur (`http://localhost:8090`)

| Méthode | Chemin | Description |
|---|---|---|
| `GET` | `/api/v1/offers?origin=&destination=&date=&modes=` | Recherche agrégée en parallèle sur rail, air et autopartage. En cas de panne d'un opérateur, renvoie un résultat partiel avec `unavailableOperators`. |
| `POST` | `/api/v1/trip-bookings` (en-tête `Idempotency-Key` facultatif) | Réservation multimodale (rail, air, autopartage) : **201** si `CONFIRMED`, **409** si `COMPENSATED` ou `COMPENSATING`. |
| `GET` | `/api/v1/trip-bookings/{id}` | Dossier de voyage et état de chaque étape. |
| `POST` | `/api/v1/trip-bookings/{id}/cancellation` | Annulation d'un voyage confirmé (idempotente). |

```bash
curl -X POST localhost:8094/api/v1/trip-bookings -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: 1b6f…' -d '{
    "travellerId": "voyageur-42",
    "legs": [ {"offerId": "RAIL:RAIL-CAS-RAB-0730", "seats": 1},
              {"offerId": "AIR:AIR-RBA-ORY-1200",   "seats": 1},
              {"offerId": "CARSHARING:CAR-ORY-001", "seats": 1} ] }'
```

### Opérateurs (`:8091` rail, `:8092` air, `:8093` autopartage)

Les trois opérateurs exposent la même API (`contracts/operator-api.yaml`) :
- `GET /api/v1/offers`
- `POST /api/v1/holds`
- `POST /api/v1/holds/{holdId}/confirmation`
- `DELETE /api/v1/bookings/{reference}`

`/actuator/health` vérifie la disponibilité de chaque service. Pour les bridges, il vérifie aussi le legacy : appel `_non_existent()` en IIOP pour le rail et lecture du WSDL pour l'aérien.

L'inventaire d'exemple contient les offres `CAR-ORY-001`, `CAR-CMN-001` et `CAR-RBA-001`. Les maintiens expirent après 10 minutes ; l'inventaire et les maintiens sont en mémoire et sont réinitialisés au redémarrage du service.

## Services complémentaires

- **Autopartage** : le service `carsharing-service` implémente `contracts/operator-api.yaml`. L'orchestrateur utilise `http://carsharing-service:8080` par défaut ; `CARSHARING_URL` peut remplacer cette adresse.
- **Notifications** : le service `notification-service` consomme `mobility.saga.events`, déduplique les événements par `eventId` et les expose via `/api/v1/notifications`.

## Points d'architecture (détails dans `docs/adr/`)

1. **Couche anti-corruption** ([ADR 0001](docs/adr/0001-modele-canonique-et-couche-anti-corruption.md)). Les types IDL et JAXB ne sortent jamais des adaptateurs. Les contrats legacy ne sont pas copiés : ils sont compilés depuis le starter kit à chaque build.
2. **Bridges** ([ADR 0002](docs/adr/0002-bridges-de-protocole.md)) :
   - JacORB fonctionne sous Java 25 grâce à l'ajout de l'API `javax.rmi`.
   - Le bridge relit l'IOR quand le serveur CORBA redémarre.
   - Un appel est rejoué seulement s'il est idempotent ou si l'ORB renvoie `COMPLETED_NO`.
   - `hold` et `confirm` deviennent idempotents (le legacy ne l'est pas).
3. **Saga orchestrée** ([ADR 0003](docs/adr/0003-saga-orchestree.md)) :
   - L'avancement est enregistré dans un journal persistant.
   - Les étapes engagées sont compensées en ordre inverse.
   - Les issues incertaines (time-out) sont gérées explicitement.
   - La phase confirm respecte la fenêtre de maintien de 10 min.
   - Une saga interrompue est reprise automatiquement.
4. **Outbox, résilience et traçabilité** ([ADR 0004](docs/adr/0004-evenements-outbox-resilience-tracing.md)) :
   - Outbox transactionnelle vers Kafka.
   - Retry réservé aux pannes techniques, et un circuit breaker par opérateur.
   - Une seule trace OpenTelemetry couvre REST → IIOP et REST → SOAP.
   - Les journaux sont corrélés par `traceId`.

## Scénarios démontrés (`demo/demo.sh`)

| # | Scénario | Résultat attendu |
|---|---|---|
| 1 | Recherche Casablanca, 15/11 | offres rail (CORBA) et air (SOAP) au même format |
| 2 | Train CAS→RAB + vol RAB→ORY + voiture à Paris | `201 CONFIRMED`, références rail, air et autopartage |
| 3 | Même requête, même `Idempotency-Key` | même dossier, aucun nouvel appel legacy |
| 4 | Train ×4 + vol `AIR-CMN-MAD-1800` ×4 (3 places) | `409 COMPENSATED`, train `RELEASED`, places inchangées |
| 5 | Annulation envoyée deux fois | `CANCELLED`, une seule annulation chez chaque legacy |

Panne du rail (`docker compose stop rail` depuis la racine du dépôt), observée pendant les tests :
- La recherche renvoie un résultat partiel.
- Une réservation passe en `COMPENSATING`.
- Le circuit breaker `rail` s'ouvre (`/actuator/circuitbreakers`).
- Après `docker compose start rail`, le bridge relit le nouvel IOR et la reprise automatique termine la compensation.

## Tests

| Module | Tests | Ce qui est vérifié |
|---|---|---|
| `canonical-model` | 5 | identifiants canoniques, montants |
| `bridge-core` | 6 | idempotence de `hold` et `confirm`, codes 409, 503, 422 et 400 |
| `rail-bridge` | 5 | **vrai IIOP** (servant POA généré depuis l'IDL), mapping, `NotAvailable`, reconnexion après changement d'IOR |
| `air-bridge` | 5 | vrais messages SOAP (MockWebServiceServer), SOAP Fault, panne réseau |
| `carsharing-service` | 5 | recherche, stock, idempotence, expiration, confirmation et annulation |
| `saga-orchestrator` | 11 | nominal, échec au hold, échec au confirm, confirm incertain, fenêtre expirée, panne pendant la compensation, idempotence, annulation |
| `api-gateway` | 3 | recherche, réservation avec clé d'idempotence, consultation et annulation |
| `notification-service` | 3 | persistance, déduplication, filtrage des événements |
