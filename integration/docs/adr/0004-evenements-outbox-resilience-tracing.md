# ADR 0004 — Événements (outbox Kafka), résilience et traçabilité

- **Statut** : accepté

## Événements : outbox transactionnelle → Kafka

- Les étapes de la saga sont **publiées** sur `mobility.saga.events` (clé = bookingId, donc ordre
  garanti par réservation). Contrat : `contracts/saga-events.asyncapi.yaml`.
- Écrire en base PUIS dans Kafka serait une « double écriture » non atomique. L'événement est donc
  inséré dans la table `outbox_event` **dans la même transaction** que l'état de la saga ;
  `OutboxPublisher` le relaie ensuite. Kafka en panne ⇒ la saga continue, les événements partent
  au retour du broker.
- Livraison **au moins une fois** : les consommateurs (notifications) dédupliquent sur `eventId`.
- Le pilotage de la saga reste **synchrone** (orchestration) ; Kafka sert à informer (notifications,
  dossier de voyage, audit), pas à commander les legacy, qui ne savent pas consommer d'événements.

## Résilience

| Mécanisme | Où | Réglage |
|---|---|---|
| Délais | RestClient de la saga ; JacORB ; Spring WS | 2 s connexion / 8 s lecture ; 3 s / 5 s |
| Retry (backoff exponentiel) | saga → bridges, **pannes techniques seulement** | 3 tentatives, 300 ms ×2 |
| Circuit breaker | un par opérateur (`rail`, `air`, `carsharing`) | 50 % d'échecs sur 10 appels, ouvert 20 s |
| Reconnexion IOR | rail-bridge | relecture du fichier IOR sur échec IIOP |
| Résultat partiel | recherche agrégée | un opérateur en panne ⇒ `unavailableOperators` |

Les erreurs métier (409) sont **ignorées** par le circuit breaker et **jamais** rejouées.

## Traçabilité distribuée

- Micrometer Tracing → OpenTelemetry → OTLP → Jaeger (`http://localhost:16686`).
- Le `RestClient.Builder` propage `traceparent` (W3C) de la saga vers les bridges ; chaque appel
  legacy est un span `legacy.call` (`rail hold`, `air confirm`…) : on voit la traversée
  REST → IIOP et REST → SOAP dans une même trace.
- Journaux corrélés : `[service,traceId,spanId]` dans chaque ligne.
- L'outbox étant asynchrone, l'identifiant de la trace d'origine est conservé dans l'événement
  (en-tête Kafka `originTraceId`).
- Limite : le contexte n'est pas propagé *dans* IIOP (service context) ni dans l'en-tête SOAP, les
  legacy ne sauraient pas l'exploiter.
