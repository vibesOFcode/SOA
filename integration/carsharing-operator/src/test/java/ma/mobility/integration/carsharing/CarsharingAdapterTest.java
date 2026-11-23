package ma.mobility.integration.carsharing;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.observation.ObservationRegistry;
import ma.mobility.integration.bridge.core.BridgeExceptionHandler;
import ma.mobility.integration.bridge.core.IdempotencyStore;
import ma.mobility.integration.bridge.core.OperatorController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CarsharingAdapterTest {

    private CarsharingAdapter adapter;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        adapter = new CarsharingAdapter(Clock.systemUTC());
        OperatorController controller = new OperatorController(
                adapter,
                new IdempotencyStore(Duration.ofMinutes(30)),
                ObservationRegistry.NOOP,
                Clock.systemUTC());
        mvc = MockMvcBuilders
                .standaloneSetup(controller)
                .setControllerAdvice(new BridgeExceptionHandler())
                .build();
    }

    // -------------------------------------------------------------------------
    //  Recherche
    // -------------------------------------------------------------------------

    @Test
    void searchRetourneDesOffres() throws Exception {
        mvc.perform(get("/api/v1/offers")
                        .param("origin", "Rabat")
                        .param("date", "2026-11-15"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].mode").value("CARSHARING"))
                .andExpect(jsonPath("$[0].offerId").value(org.hamcrest.Matchers.startsWith("CARSHARING:")));
    }

    @Test
    void searchSansFiltreRetourneToutLeCatalogue() throws Exception {
        mvc.perform(get("/api/v1/offers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(CarsharingCatalogue.ALL.size()));
    }

    @Test
    void searchSurDestinationInconnueRetourneListeVide() throws Exception {
        mvc.perform(get("/api/v1/offers").param("origin", "Tombouctou"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    // -------------------------------------------------------------------------
    //  Hold
    // -------------------------------------------------------------------------

    @Test
    void holdNominal201() throws Exception {
        mvc.perform(post("/api/v1/holds")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"CARSHARING:CARSHARING-RBA-002\",\"seats\":1}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.holdId").value(org.hamcrest.Matchers.startsWith("HOLD-CARSHARING-")))
                .andExpect(jsonPath("$.mode").value("CARSHARING"));
    }

    @Test
    void holdOffreInconnueRetourne409() throws Exception {
        mvc.perform(post("/api/v1/holds")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"CARSHARING:INCONNU\",\"seats\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_AVAILABLE"));
    }

    @Test
    void holdPlusDeplacesRetourne409() throws Exception {
        // CARSHARING-RBA-001 n'a qu'1 place
        mvc.perform(post("/api/v1/holds")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"CARSHARING:CARSHARING-RBA-001\",\"seats\":2}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_AVAILABLE"));
    }

    @Test
    void holdIdempotentMemeCleMemeResultat() throws Exception {
        String body = "{\"offerId\":\"CARSHARING:CARSHARING-CMN-001\",\"seats\":1}";

        // Premier appel : crée le hold
        String firstResponse = mvc.perform(post("/api/v1/holds")
                        .header("Idempotency-Key", "saga-test-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String firstHoldId = new ObjectMapper().readTree(firstResponse).get("holdId").asText();

        // Deuxième appel avec la même clé → doit retourner exactement le même holdId
        String secondResponse = mvc.perform(post("/api/v1/holds")
                        .header("Idempotency-Key", "saga-test-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String secondHoldId = new ObjectMapper().readTree(secondResponse).get("holdId").asText();

        assertThat(secondHoldId).isEqualTo(firstHoldId);
    }

    // -------------------------------------------------------------------------
    //  Confirm
    // -------------------------------------------------------------------------

    @Test
    void confirmNominal200() throws Exception {
        // 1) Hold
        String holdResponse = mvc.perform(post("/api/v1/holds")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"CARSHARING:CARSHARING-CMN-001\",\"seats\":1}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        String holdId = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(holdResponse).get("holdId").asText();

        mvc.perform(post("/api/v1/holds/" + holdId + "/confirmation"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingRef").value(org.hamcrest.Matchers.startsWith("BK-CARSHARING-")))
                .andExpect(jsonPath("$.holdId").value(holdId))
                .andExpect(jsonPath("$.mode").value("CARSHARING"));
    }

    @Test
    void confirmHoldInconnuRetourne409() throws Exception {
        mvc.perform(post("/api/v1/holds/HOLD-CARSHARING-inconnu/confirmation"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_AVAILABLE"));
    }

    @Test
    void confirmExpireRetourne409() {
        // Créer le hold à t=0
        Clock clockT0 = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
        CarsharingAdapter adapteur = new CarsharingAdapter(clockT0);
        String holdId = adapteur.hold("CARSHARING-CMN-001", 1);

        Clock clockT11 = Clock.fixed(Instant.EPOCH.plus(Duration.ofMinutes(11)), ZoneOffset.UTC);
        CarsharingAdapter adapteurFutur = new CarsharingAdapter(clockT11);
        assertThat(org.assertj.core.api.ThrowableAssert.catchThrowable(
                () -> adapteurFutur.confirm(holdId)))
                .isInstanceOf(ma.mobility.integration.bridge.core.NotAvailableException.class)
                .hasMessageContaining("inconnu");
    }

    // -------------------------------------------------------------------------
    //  Cancel
    // -------------------------------------------------------------------------

    @Test
    void cancelHoldIdRetourneHoldReleased() throws Exception {
        // Hold
        String holdResponse = mvc.perform(post("/api/v1/holds")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"CARSHARING:CARSHARING-RBA-002\",\"seats\":1}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String holdId = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(holdResponse).get("holdId").asText();

        mvc.perform(delete("/api/v1/bookings/" + holdId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("HOLD_RELEASED"));
    }

    @Test
    void cancelBookingRefRetourneBookingCancelled() throws Exception {
        // Hold
        String holdResponse = mvc.perform(post("/api/v1/holds")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"CARSHARING:CARSHARING-RBA-003\",\"seats\":1}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String holdId = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(holdResponse).get("holdId").asText();

        String confirmResponse = mvc.perform(post("/api/v1/holds/" + holdId + "/confirmation"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String bookingRef = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(confirmResponse).get("bookingRef").asText();

        mvc.perform(delete("/api/v1/bookings/" + bookingRef))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("BOOKING_CANCELLED"));
    }

    @Test
    void cancelReferenceInconnueEstIdempotente() throws Exception {
        mvc.perform(delete("/api/v1/bookings/INCONNU"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NOTHING_TO_CANCEL"));
    }

    @Test
    void cancelDeuxFoisEstIdempotent() throws Exception {
        String holdResponse = mvc.perform(post("/api/v1/holds")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"CARSHARING:CARSHARING-FES-001\",\"seats\":1}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String holdId = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(holdResponse).get("holdId").asText();

        mvc.perform(delete("/api/v1/bookings/" + holdId)).andExpect(status().isOk());
        mvc.perform(delete("/api/v1/bookings/" + holdId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NOTHING_TO_CANCEL"));
    }

    // -------------------------------------------------------------------------
    //  Describe
    // -------------------------------------------------------------------------

    @Test
    void describeRetourneLeModeCarsharing() throws Exception {
        mvc.perform(get("/api/v1/operator"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("CARSHARING"))
                .andExpect(jsonPath("$.holdTtlSeconds").value(600));
    }

    // -------------------------------------------------------------------------
    //  Saga : libération des places après cancel
    // -------------------------------------------------------------------------

    @Test
    void lesPlacesSontRestitueeApresCancel() throws Exception {
        String body = "{\"offerId\":\"CARSHARING:CARSHARING-RBA-001\",\"seats\":1}";

        String holdResponse = mvc.perform(post("/api/v1/holds")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String holdId = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(holdResponse).get("holdId").asText();

        mvc.perform(post("/api/v1/holds").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());

        mvc.perform(delete("/api/v1/bookings/" + holdId)).andExpect(status().isOk());

        mvc.perform(post("/api/v1/holds").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
    }
}
