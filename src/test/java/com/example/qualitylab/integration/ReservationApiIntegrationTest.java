package com.example.qualitylab.integration;

import com.example.qualitylab.repository.ReservationRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full-stack tests: HTTP request -> controller -> service -> H2 database,
 * driven through MockMvc. The database is reset to the seed data before
 * every test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Sql(scripts = "/reset-data.sql")
class ReservationApiIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ReservationRepository reservationRepository;

    private ResultActions postReservation(String json) throws Exception {
        return mvc.perform(post("/api/reservations")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    private ResultActions postReservation(long itemId, int qty, String key) throws Exception {
        return postReservation("""
                {"itemId": %d, "qty": %d, "requestKey": "%s"}
                """.formatted(itemId, qty, key));
    }

    private void assertAvailableStock(long itemId, int expected) throws Exception {
        mvc.perform(get("/api/items/{id}", itemId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableStock").value(expected));
    }

    // ---------- GET /api/items/{id} ----------

    @Test
    void getItem_returnsItemWithAvailableStock() throws Exception {
        mvc.perform(get("/api/items/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.sku").value("SKU-0001"))
                .andExpect(jsonPath("$.name").value("Steel bolt M8"))
                .andExpect(jsonPath("$.availableStock").value(100));
    }

    @Test
    void getItem_unknownId_returns404WithErrorJson() throws Exception {
        mvc.perform(get("/api/items/999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ITEM_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Item 999 does not exist"));
    }

    @Test
    void getItem_nonNumericId_returns400() throws Exception {
        mvc.perform(get("/api/items/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    // ---------- POST /api/reservations ----------

    @Test
    void reserve_happyPath_returns201WithLocationAndDecreasesStock() throws Exception {
        postReservation(1, 5, "it-happy")
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", matchesPattern("/api/reservations/\\d+")))
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.itemId").value(1))
                .andExpect(jsonPath("$.qty").value(5))
                .andExpect(jsonPath("$.requestKey").value("it-happy"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty());

        assertAvailableStock(1, 95);
    }

    @Test
    void reserve_repeatedWithSameRequestKey_returns200WithSameIdAndNoDuplicate() throws Exception {
        String body = postReservation(1, 2, "it-idem")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        int firstId = JsonPath.read(body, "$.id");

        postReservation(1, 2, "it-idem")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(firstId));

        assertAvailableStock(1, 98);
        assertThat(reservationRepository.count()).isEqualTo(1);
    }

    @Test
    void reserve_replayResponse_isIdenticalToOriginalResponse() throws Exception {
        String first = postReservation(2, 4, "it-replay-body")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        String replay = postReservation(2, 4, "it-replay-body")
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(replay).isEqualTo(first);
    }

    @Test
    void reserve_sameRequestKeyDifferentQty_returns409() throws Exception {
        postReservation(1, 2, "it-reuse").andExpect(status().isCreated());

        postReservation(1, 3, "it-reuse")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REQUEST_KEY_REUSED"));

        assertAvailableStock(1, 98);
    }

    @Test
    void reserve_differentRequestKeysSamePayload_createsTwoReservations() throws Exception {
        postReservation(1, 2, "order-A").andExpect(status().isCreated());
        postReservation(1, 2, "order-B")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.requestKey").value("order-B"));

        assertAvailableStock(1, 96);
        assertThat(reservationRepository.count()).isEqualTo(2);
    }

    @Test
    void reserve_rejectsQtyExceedingAvailableStock_with409() throws Exception {
        postReservation(4, 11, "it-overdraw")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_STOCK"))
                .andExpect(jsonPath("$.message").value("Requested 11 unit(s) of item 4 but only 10 available"));

        assertAvailableStock(4, 10);
        assertThat(reservationRepository.count()).isZero();
    }

    @Test
    void reserve_allowsQtyEqualToAvailableStock() throws Exception {
        postReservation(4, 10, "it-exact").andExpect(status().isCreated());

        assertAvailableStock(4, 0);
    }

    @Test
    void reserve_rejectsZeroQty_with400AndDoesNotChangeState() throws Exception {
        postReservation(1, 0, "it-zero")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("qty: must be greater than or equal to 1"));

        assertAvailableStock(1, 100);
        assertThat(reservationRepository.count()).isZero();
    }

    @Test
    void reserve_rejectsMissingFields_with400ListingEachField() throws Exception {
        postReservation("{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value(allOf(
                        containsString("itemId"),
                        containsString("qty"),
                        containsString("requestKey"))));
    }

    @Test
    void reserve_rejectsMalformedJson_with400() throws Exception {
        postReservation("{\"itemId\": 1, \"qty\": ")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void reserve_unknownItem_returns404AndCreatesNothing() throws Exception {
        postReservation(999, 1, "it-missing-item")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ITEM_NOT_FOUND"));

        assertThat(reservationRepository.count()).isZero();
    }

    // ---------- DELETE /api/reservations/{id} ----------

    @Test
    void release_happyPath_returns200AndRestoresStock() throws Exception {
        String body = postReservation(3, 15, "it-release")
                .andReturn().getResponse().getContentAsString();
        int id = JsonPath.read(body, "$.id");
        assertAvailableStock(3, 25);

        mvc.perform(delete("/api/reservations/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.status").value("RELEASED"));

        assertAvailableStock(3, 40);
    }

    @Test
    void release_twice_returns409AndDoesNotAddStockTwice() throws Exception {
        String body = postReservation(3, 15, "it-double")
                .andReturn().getResponse().getContentAsString();
        int id = JsonPath.read(body, "$.id");
        mvc.perform(delete("/api/reservations/{id}", id)).andExpect(status().isOk());

        mvc.perform(delete("/api/reservations/{id}", id))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_RELEASED"));

        assertAvailableStock(3, 40);
    }

    @Test
    void release_unknownReservation_returns404() throws Exception {
        mvc.perform(delete("/api/reservations/{id}", 777))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESERVATION_NOT_FOUND"));
    }

    // ---------- GET /api/reservations?itemId= ----------

    @Test
    void list_returnsReservationsForItemInCreationOrder() throws Exception {
        postReservation(2, 1, "it-list-a").andExpect(status().isCreated());
        postReservation(2, 2, "it-list-b").andExpect(status().isCreated());
        postReservation(1, 1, "it-list-other").andExpect(status().isCreated());

        mvc.perform(get("/api/reservations").param("itemId", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].requestKey").value("it-list-a"))
                .andExpect(jsonPath("$[1].requestKey").value("it-list-b"));
    }

    @Test
    void list_itemWithoutReservations_returnsEmptyArray() throws Exception {
        mvc.perform(get("/api/reservations").param("itemId", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void list_withoutItemId_returns400() throws Exception {
        mvc.perform(get("/api/reservations"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void list_unknownItem_returns404() throws Exception {
        mvc.perform(get("/api/reservations").param("itemId", "999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ITEM_NOT_FOUND"));
    }

    // ---------- error format ----------

    @Test
    void unknownEndpoint_returns404InSameErrorFormat() throws Exception {
        mvc.perform(get("/api/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").isString());
    }
}
