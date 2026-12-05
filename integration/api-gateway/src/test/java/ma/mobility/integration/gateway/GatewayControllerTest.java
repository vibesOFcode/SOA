package ma.mobility.integration.gateway;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(GatewayController.class)
class GatewayControllerTest {
    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @MockitoBean
    OrchestratorClient orchestrator;

    @Test
    void forwardsOfferSearch() throws Exception {
        when(orchestrator.search(any(), any(), any(), anyList()))
                .thenReturn(ResponseEntity.ok(json.readTree("{\"offers\":[{\"offerId\":\"RAIL:R1\"}]}")));

        mvc.perform(get("/api/v1/offers")
                        .param("origin", "Casablanca")
                        .param("destination", "Rabat")
                        .param("date", "2026-11-15")
                        .param("modes", "RAIL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offers[0].offerId").value("RAIL:R1"));
    }

    @Test
    void forwardsBookingAndIdempotencyKey() throws Exception {
        when(orchestrator.book(any(), anyString()))
                .thenReturn(ResponseEntity.status(HttpStatus.CREATED)
                        .body(json.readTree("{\"status\":\"CONFIRMED\"}")));

        mvc.perform(post("/api/v1/trip-bookings")
                        .header("Idempotency-Key", "demo-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"travellerId\":\"demo\",\"legs\":[{\"offerId\":\"RAIL:R1\",\"seats\":1}]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
    }

    @Test
    void forwardsGetAndCancellation() throws Exception {
        UUID id = UUID.fromString("d458d642-1a4e-4a4c-a83f-8b0481dbd4d5");
        when(orchestrator.getBooking(id))
                .thenReturn(ResponseEntity.ok(json.readTree("{\"id\":\"" + id + "\"}")));
        when(orchestrator.cancel(id))
                .thenReturn(ResponseEntity.ok(json.readTree("{\"status\":\"CANCELLED\"}")));

        mvc.perform(get("/api/v1/trip-bookings/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()));
        mvc.perform(post("/api/v1/trip-bookings/{id}/cancellation", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }
}
