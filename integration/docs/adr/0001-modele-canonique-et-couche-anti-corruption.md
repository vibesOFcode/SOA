# ADR 0001 — Modèle canonique et couche anti-corruption

- **Statut** : accepté
- **Contexte** : le rail expose `mobility::rail::Trip` en IIOP (IDL), l'aérien `air:Flight` en XML (XSD),
  l'autopartage du JSON. Les trois décrivent la même chose avec des types, des conventions et des
  mécanismes d'erreur différents (exception utilisateur CORBA, SOAP Fault, HTTP).

## Décision

1. Un module `canonical-model` **sans aucune dépendance technique** (ni CORBA, ni JAXB, ni Spring)
   définit le pivot : `Offer`, `Money`, `TransportMode`, `OfferId`, messages `Holds.*`, codes d'erreur.
2. Chaque protocole est traduit dans **un seul** adaptateur (`RailCorbaAdapter`, `AirSoapAdapter`),
   derrière le port `OperatorAdapter`. Aucun type `mobility.rail.*` ou JAXB n'en sort.
3. L'identifiant d'offre est **canonique et auto-routable** : `MODE:ref` (`RAIL:RAIL-CAS-RAB-0730`).
   Le client n'a jamais à savoir quel protocole se cache derrière une offre ; la saga route par le préfixe.
4. Les prix restent en **unités mineures entières** (`amountMinor` + devise ISO) comme dans les deux
   legacy : pas de flottant, pas d'arrondi.
5. Les dates sont des `LocalDateTime` (les legacy n'ont pas de fuseau) ; une donnée non conforme au
   contrat est **écartée et journalisée**, jamais propagée.
6. Erreurs canoniques : `409 NOT_AVAILABLE` (refus métier, ne pas rejouer) vs
   `503 OPERATOR_UNAVAILABLE` (panne technique, rejouable). Cette distinction pilote la saga, le retry
   et le circuit breaker.

## Conséquences

- (+) Ajouter un opérateur = écrire un adaptateur ; ni la saga ni la passerelle ne changent.
- (+) Les contrats legacy ne sont **jamais copiés** : stubs IDL et classes JAXB sont générés au build
  depuis les fichiers du starter kit. Une évolution de contrat casse le build du bridge, pas la prod.
- (−) Le modèle canonique est un plus petit dénominateur commun (ex. pas de classe tarifaire).
- (−) `expiresAt` du maintien est **estimé** par le bridge (le legacy ne le renvoie pas).
