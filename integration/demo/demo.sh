#!/usr/bin/env bash
# =====================================================================
#  Scénario de démonstration rejouable — couche d'intégration.
#  Prérequis : "docker compose up --build" à la racine du dépôt.
#
#    ./integration/demo/demo.sh            (orchestrateur sur localhost:8090)
#    SAGA=http://hote:8090 ./integration/demo/demo.sh
#
#  1. recherche agrégée (CORBA + SOAP en parallèle, modèle canonique)
#  2. réservation nominale train + avion           -> 201 CONFIRMED
#  3. rejeu idempotent (même Idempotency-Key)      -> même dossier, aucun nouvel appel legacy
#  4. échec : vol quasi complet (3 places)         -> 409 COMPENSATED, train libéré
#  5. annulation du voyage confirmé, rejouée       -> CANCELLED, une seule annulation legacy
# =====================================================================
set -euo pipefail
SAGA=${SAGA:-http://localhost:8090}
RUN=$(date +%s)
JSON='Content-Type: application/json'

title() { printf '\n\033[1m== %s\033[0m\n' "$*"; }
pretty() { python3 -m json.tool 2>/dev/null || cat; }
seats() {
  curl -fsS "$SAGA/api/v1/offers?origin=Casablanca&date=2026-11-15" | python3 -c '
import sys, json
d = json.load(sys.stdin)
for o in d["offers"]:
    if o["offerId"] in ("RAIL:RAIL-CAS-RAB-0900", "AIR:AIR-CMN-MAD-1800"):
        print("   %-24s %3d place(s)" % (o["offerId"], o["seatsAvailable"]))'
}
summary() {
  python3 -c '
import sys, json
d = json.load(sys.stdin)
print("   dossier", d["id"], "->", d["status"], ("| " + d["failureReason"]) if d.get("failureReason") else "")
for l in d["legs"]:
    print("     étape %d %-10s %-15s %s" % (l["seq"], l["mode"], l["status"], l.get("bookingRef") or l.get("holdId") or ""))'
}

title "1. Recherche agrégée Casablanca -> * le 2026-11-15 (rail CORBA + aérien SOAP)"
curl -fsS "$SAGA/api/v1/offers?origin=Casablanca&date=2026-11-15" | python3 -c '
import sys, json
d = json.load(sys.stdin)
for o in d["offers"]:
    print("   %-26s %-10s -> %-10s %s  %8.2f %s" % (o["offerId"], o["origin"], o["destination"],
          o["departure"], o["unitPrice"]["amountMinor"] / 100, o["unitPrice"]["currency"]))
print("   opérateurs indisponibles :", d["unavailableOperators"] or "aucun")'

title "2. Réservation nominale : train Casablanca->Rabat 07:30 + vol Rabat->Paris 12:00"
BODY='{"travellerId":"demo","legs":[{"offerId":"RAIL:RAIL-CAS-RAB-0730","seats":1},{"offerId":"AIR:AIR-RBA-ORY-1200","seats":1}]}'
RESP=$(curl -sS -X POST "$SAGA/api/v1/trip-bookings" -H "$JSON" -H "Idempotency-Key: demo-$RUN" -d "$BODY" -w '\n%{http_code}')
CODE=${RESP##*$'\n'}; RESP=${RESP%$'\n'*}
echo "   HTTP $CODE"; echo "$RESP" | summary
BOOKING_ID=$(echo "$RESP" | python3 -c 'import sys,json; print(json.load(sys.stdin)["id"])')

title "3. Rejeu de la MÊME requête (même Idempotency-Key) : pas de nouvelle saga"
curl -sS -X POST "$SAGA/api/v1/trip-bookings" -H "$JSON" -H "Idempotency-Key: demo-$RUN" -d "$BODY" \
  -w '   HTTP %{http_code}\n' -o >(summary)
sleep 1

title "4. Échec compensé : train 4 places + vol AIR-CMN-MAD-1800 (3 places seulement)"
echo "   places AVANT :"; seats
curl -sS -X POST "$SAGA/api/v1/trip-bookings" -H "$JSON" \
  -d '{"travellerId":"demo","legs":[{"offerId":"RAIL:RAIL-CAS-RAB-0900","seats":4},{"offerId":"AIR:AIR-CMN-MAD-1800","seats":4}]}' \
  -w '   HTTP %{http_code}\n' -o >(summary)
sleep 1
echo "   places APRÈS (identiques : le maintien ferroviaire a été libéré) :"; seats

title "5. Annulation du voyage $BOOKING_ID, envoyée deux fois"
for i in 1 2; do
  curl -fsS -X POST "$SAGA/api/v1/trip-bookings/$BOOKING_ID/cancellation" | summary
done

title "Pour aller plus loin"
cat <<EOF
   Événements Kafka : docker exec kafka /opt/kafka/bin/kafka-console-consumer.sh \\
                        --bootstrap-server localhost:9092 --topic mobility.saga.events --from-beginning
   Traces           : http://localhost:16686  (service saga-orchestrator)
   Logs legacy      : docker logs rail-operator-corba | docker logs air-partner-soap
EOF
