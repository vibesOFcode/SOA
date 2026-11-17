package ma.mobility.integration.bridge.core;

import io.micrometer.observation.ObservationRegistry;
import ma.mobility.integration.canonical.Holds.CancelStatus;
import ma.mobility.integration.canonical.Offer;
import ma.mobility.integration.canonical.TransportMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OperatorControllerTest {

    /** Opérateur factice reproduisant les sémantiques legacy (hold/confirm NON idempotents). */
    static class FakeOperator implements OperatorAdapter {
        final AtomicInteger holdCalls = new AtomicInteger();
        final AtomicInteger confirmCalls = new AtomicInteger();

        public TransportMode mode() { return TransportMode.RAIL; }
        public String operatorName() { return "fake"; }
        public List<Offer> search(String o, String d, LocalDate date) { return List.of(); }

        public String hold(String ref, int seats) {
            if (seats > 3) throw new NotAvailableException("Plus assez de places");
            if (ref.equals("DOWN")) throw new OperatorUnavailableException("ORB injoignable");
            return "HOLD-" + holdCalls.incrementAndGet();
        }

        public String confirm(String holdId) {
            if (confirmCalls.incrementAndGet() > 1) throw new NotAvailableException("Maintien déjà consommé");
            return "BK-" + holdId;
        }

        public CancelStatus cancel(String reference) { return CancelStatus.ACKNOWLEDGED; }
    }

    private FakeOperator operator;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        operator = new FakeOperator();
        OperatorController controller = new OperatorController(operator,
                new IdempotencyStore(Duration.ofMinutes(5)), ObservationRegistry.NOOP, Clock.systemUTC());
        mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new BridgeExceptionHandler()).build();
    }

    private static String holdBody(String offerId, int seats) {
        return "{\"offerId\":\"" + offerId + "\",\"seats\":" + seats + "}";
    }

    @Test
    void unHoldRejoueAvecLaMemeCleNAtteintLeLegacyQuUneFois() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(post("/api/v1/holds").header("Idempotency-Key", "saga-1-leg-0")
                            .contentType(MediaType.APPLICATION_JSON).content(holdBody("RAIL:T1", 1)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.holdId").value("HOLD-1"))
                    .andExpect(jsonPath("$.offerId").value("RAIL:T1"));
        }
        assertThat(operator.holdCalls).hasValue(1);
    }

    @Test
    void laMemeCleAvecUnAutreContenuEstRefusee() throws Exception {
        mvc.perform(post("/api/v1/holds").header("Idempotency-Key", "k")
                .contentType(MediaType.APPLICATION_JSON).content(holdBody("T1", 1))).andExpect(status().isCreated());
        mvc.perform(post("/api/v1/holds").header("Idempotency-Key", "k")
                        .contentType(MediaType.APPLICATION_JSON).content(holdBody("T1", 2)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
    }

    @Test
    void unConfirmRejoueRenvoieLaMemeReferenceAuLieuDEchouer() throws Exception {
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/api/v1/holds/HOLD-9/confirmation"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.bookingRef").value("BK-HOLD-9"));
        }
        assertThat(operator.confirmCalls).hasValue(1);
    }

    @Test
    void erreurMetier409EtErreurTechnique503() throws Exception {
        mvc.perform(post("/api/v1/holds").contentType(MediaType.APPLICATION_JSON).content(holdBody("T1", 4)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_AVAILABLE"));
        mvc.perform(post("/api/v1/holds").contentType(MediaType.APPLICATION_JSON).content(holdBody("DOWN", 1)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("OPERATOR_UNAVAILABLE"));
    }

    @Test
    void uneOffreDUnAutreModeEstRefusee() throws Exception {
        mvc.perform(post("/api/v1/holds").contentType(MediaType.APPLICATION_JSON).content(holdBody("AIR:F1", 1)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void cancelEstToujoursUnSucces() throws Exception {
        mvc.perform(delete("/api/v1/bookings/inconnu"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACKNOWLEDGED"));
    }
}
