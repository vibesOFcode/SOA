package ma.mobility.integration.saga.events;

public enum SagaEventType {
    SAGA_STARTED,
    LEG_HELD,
    LEG_HOLD_FAILED,
    LEG_CONFIRMED,
    LEG_CONFIRM_FAILED,
    LEG_COMPENSATED,
    LEG_COMPENSATION_FAILED,
    /** Toutes les étapes confirmées : à notifier au voyageur. */
    SAGA_CONFIRMED,
    SAGA_COMPENSATING,
    /** Échec entièrement compensé : à notifier au voyageur. */
    SAGA_COMPENSATED,
    TRIP_CANCELLATION_REQUESTED,
    TRIP_CANCELLED
}
