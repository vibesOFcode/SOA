# ADR 0002 — Bridges de protocole dédiés (CORBA↔REST, SOAP↔REST) plutôt qu'un ESB

- **Statut** : accepté
- **Contexte** : il faut exposer deux legacy non modifiables (CORBA/JacORB, SOAP/Spring WS) à des
  microservices REST. Options : (a) un ESB central (Camel, Mule) qui médie tout ; (b) un bridge
  léger par legacy exposant une API REST commune ; (c) appeler CORBA/SOAP directement depuis la saga.

## Décision

Option (b) : **un microservice bridge par legacy**, tous construits sur `bridge-core`, qui expose
la même API REST canonique (`contracts/operator-api.yaml`).

- `rail-bridge` : client JacORB. Bootstrap par **fichier IOR** (volume partagé), `string_to_object`
  puis `RailBookingHelper.narrow`.
- `air-bridge` : client Spring WS (`WebServiceTemplate` + JAXB généré depuis le XSD fourni).

### Points durs traités dans le bridge CORBA

| Problème | Traitement |
|---|---|
| JacORB 3.9 a besoin de `javax.rmi.CORBA`, retiré du JDK en Java 11 | ajout de la seule API `jboss-rmi-api_1.0_spec` (pas de conflit avec `org.omg.*`) — le bridge s'exécute sous Java 25 |
| L'IOR change à chaque redémarrage du serveur | sur `COMM_FAILURE`/`TRANSIENT`/`OBJECT_NOT_EXIST`, la référence est invalidée et l'IOR **relu** |
| Rejouer un appel CORBA est-il sûr ? | on lit `SystemException.completed` : rejeu automatique seulement si l'opération est idempotente **ou** `COMPLETED_NO` (l'ORB garantit qu'elle n'a pas été exécutée). Un `hold` en `COMPLETED_MAYBE` n'est jamais rejoué |
| Appels bloquants | `jacorb.connection.client.pending_reply_timeout` et `connect_timeout` ; `jacorb.retries=0` (la résilience est explicite) |
| L'IOR annonce `rail:1050` | le bridge tourne dans le réseau Docker `mobilite-net` |

### Idempotence ajoutée par les bridges

Constat sur les contrats (et vérifié contre les legacy) : `hold` crée un nouveau maintien à chaque
appel, et un second `confirm` sur le même holdId échoue. Les bridges mémorisent donc les succès :
`hold` par en-tête `Idempotency-Key`, `confirm` par holdId. La saga peut alors rejouer **toutes**
ses opérations après un time-out.

## Pourquoi pas un ESB ?

- L'intelligence (routage, compensation) est dans l'orchestrateur, pas dans le tuyau
  (« smart endpoints, dumb pipes ») ; un ESB recentraliserait ce que les microservices décentralisent.
- Chaque bridge est déployable, versionnable et dimensionnable indépendamment ; une panne du bridge
  CORBA n'affecte pas l'aérien.
- (−) Un peu de code dupliqué entre bridges → factorisé dans `bridge-core`.
- Comparaison avec une médiation Camel : piste bonus, le bridge SOAP serait le bon candidat (pure
  transformation de messages, sans état de connexion comme l'IOR).

## Pourquoi pas d'appels directs depuis la saga ?

La saga ignorerait alors la différence entre IIOP et XML… à condition d'embarquer JacORB, JAXB et
leur gestion d'erreurs : la couche anti-corruption disparaîtrait.
