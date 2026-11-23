package ma.mobility.integration.carsharing;

import ma.mobility.integration.canonical.Money;
import ma.mobility.integration.canonical.Offer;
import ma.mobility.integration.canonical.OfferId;
import ma.mobility.integration.canonical.TransportMode;

import java.time.LocalDateTime;
import java.util.List;

final class CarsharingCatalogue {

    static final String OPERATOR = "carsharing-operator";

    static final List<Offer> ALL = List.of(

            // --- Rabat ---
            offer("CARSHARING-RBA-001", "Rabat", "Rabat-Ville", "2026-11-15T08:30:00", "2026-11-15T09:00:00", 15000, 1),
            offer("CARSHARING-RBA-002", "Rabat", "Rabat-Agdal", "2026-11-15T08:45:00", "2026-11-15T09:30:00", 12000, 5),
            offer("CARSHARING-RBA-003", "Rabat", "Salé",        "2026-11-15T09:00:00", "2026-11-15T09:45:00", 10000, 3),

            // --- Casablanca ---
            offer("CARSHARING-CMN-001", "Casablanca", "Casablanca-Centre", "2026-11-15T07:00:00", "2026-11-15T07:30:00", 18000, 4),
            offer("CARSHARING-CMN-002", "Casablanca", "Ain-Diab",          "2026-11-15T07:30:00", "2026-11-15T08:15:00", 20000, 2),

            // --- Paris ---
            offer("CARSHARING-CDG-001", "Paris-CDG",  "Paris-Centre",   "2026-11-15T14:00:00", "2026-11-15T15:00:00", 45000, 6),
            offer("CARSHARING-CDG-002", "Paris-CDG",  "Paris-La-Défense","2026-11-15T14:30:00", "2026-11-15T15:15:00", 38000, 3),
            offer("CARSHARING-ORY-001", "Paris-Orly", "Paris-Centre",   "2026-11-15T15:00:00", "2026-11-15T16:00:00", 42000, 4),

            // --- Marrakech ---
            offer("CARSHARING-RAK-001", "Marrakech", "Marrakech-Medina",  "2026-11-15T10:00:00", "2026-11-15T10:30:00", 8000, 5),
            offer("CARSHARING-RAK-002", "Marrakech", "Marrakech-Guéliz",  "2026-11-15T11:00:00", "2026-11-15T11:20:00", 7000, 4),

            // --- Tanger ---
            offer("CARSHARING-TNG-001", "Tanger", "Tanger-Ville", "2026-11-15T13:00:00", "2026-11-15T13:30:00", 9000, 3),

            // --- Fès ---
            offer("CARSHARING-FES-001", "Fès", "Fès-Médina",   "2026-11-15T12:00:00", "2026-11-15T12:30:00", 8500, 4),

            // --- J+1 ---
            offer("CARSHARING-RBA-004", "Rabat", "Rabat-Ville", "2026-11-16T08:30:00", "2026-11-16T09:00:00", 15000, 5),
            offer("CARSHARING-CMN-003", "Casablanca", "Casablanca-Centre", "2026-11-16T07:00:00", "2026-11-16T07:30:00", 18000, 4)
    );

    private CarsharingCatalogue() {
    }

    private static Offer offer(String id, String origin, String destination,
                                String departure, String arrival,
                                long priceMinor, int seats) {
        return new Offer(
                OfferId.of(TransportMode.CARSHARING, id).toString(),
                TransportMode.CARSHARING,
                OPERATOR,
                origin,
                destination,
                LocalDateTime.parse(departure),
                LocalDateTime.parse(arrival),
                Money.mad(priceMinor),
                seats);
    }
}
