package com.smartlibrary.backend.controller;

import com.smartlibrary.backend.config.CorsConfig;
import com.smartlibrary.backend.dto.BorrowingResponse;
import com.smartlibrary.backend.dto.CreateReservationRequest;
import com.smartlibrary.backend.dto.FulfillReservationResponse;
import com.smartlibrary.backend.dto.ReservationResponse;
import com.smartlibrary.backend.entity.BorrowingStatus;
import com.smartlibrary.backend.entity.ReservationStatus;
import com.smartlibrary.backend.exception.DuplicateReservationException;
import com.smartlibrary.backend.exception.GlobalExceptionHandler;
import com.smartlibrary.backend.exception.ResourceNotFoundException;
import com.smartlibrary.backend.security.SecurityConfig;
import com.smartlibrary.backend.service.ReservationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ReservationController.class)
@Import({SecurityConfig.class, CorsConfig.class, GlobalExceptionHandler.class})
class ReservationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ReservationService reservationService;

    private static final String CREATE_PAYLOAD = """
            {
              "bookId": 30
            }
            """;

    @Test
    @WithMockUser(username = "student@library.org", roles = "STUDENT")
    void createReservationAsStudentReturnsCreated() throws Exception {
        when(reservationService.createReservation(any(CreateReservationRequest.class), eq("student@library.org")))
                .thenReturn(sampleReservation(200L, ReservationStatus.PENDING));

        mockMvc.perform(post("/api/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_PAYLOAD))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(200))
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    @WithMockUser(username = "librarian@library.org", roles = "LIBRARIAN")
    void createReservationAsLibrarianReturnsForbidden() throws Exception {
        mockMvc.perform(post("/api/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_PAYLOAD))
                .andExpect(status().isForbidden());
    }

    @Test
    void createReservationUnauthenticatedReturnsUnauthorized() throws Exception {
        mockMvc.perform(post("/api/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_PAYLOAD))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = "student@library.org", roles = "STUDENT")
    void duplicateReservationReturnsConflict() throws Exception {
        when(reservationService.createReservation(any(CreateReservationRequest.class), eq("student@library.org")))
                .thenThrow(new DuplicateReservationException("Student already has an active pending reservation"));

        mockMvc.perform(post("/api/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_PAYLOAD))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    @WithMockUser(username = "librarian@library.org", roles = "LIBRARIAN")
    void staffCanViewAllAndPendingReservations() throws Exception {
        ReservationResponse response = sampleReservation(200L, ReservationStatus.PENDING);
        when(reservationService.getAllReservations()).thenReturn(List.of(response));
        when(reservationService.getPendingReservations()).thenReturn(List.of(response));

        mockMvc.perform(get("/api/reservations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(200));

        mockMvc.perform(get("/api/reservations/pending"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("PENDING"));
    }

    @Test
    @WithMockUser(username = "student@library.org", roles = "STUDENT")
    void studentCannotViewAllOrPendingReservations() throws Exception {
        mockMvc.perform(get("/api/reservations"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/reservations/pending"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "student@library.org", roles = "STUDENT")
    void studentCanViewOwnReservationsAndIsDeniedOtherStudents() throws Exception {
        when(reservationService.getStudentReservations(20L, "student@library.org", false))
                .thenReturn(List.of(sampleReservation(200L, ReservationStatus.PENDING)));
        when(reservationService.getStudentReservations(21L, "student@library.org", false))
                .thenThrow(new AccessDeniedException("Students can only view their own reservations"));

        mockMvc.perform(get("/api/reservations/student/20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].studentId").value(20));

        mockMvc.perform(get("/api/reservations/student/21"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "student@library.org", roles = "STUDENT")
    void studentCanCancelOwnPendingReservation() throws Exception {
        when(reservationService.cancelReservation(200L, "student@library.org", false))
                .thenReturn(sampleReservation(200L, ReservationStatus.CANCELLED));

        mockMvc.perform(put("/api/reservations/200/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    @WithMockUser(username = "librarian@library.org", roles = "LIBRARIAN")
    void librarianCanFulfillReservation() throws Exception {
        ReservationResponse fulfilled = sampleReservation(200L, ReservationStatus.FULFILLED);
        BorrowingResponse borrowing = new BorrowingResponse(
                100L, 30L, "Clean Code", "978-0132350884",
                20L, "Stu One", "student@library.org",
                10L, "Lib User", LocalDate.now(), LocalDate.now().plusDays(14),
                null, BorrowingStatus.ISSUED, Instant.now(), Instant.now()
        );
        when(reservationService.fulfillReservation(200L, "librarian@library.org"))
                .thenReturn(new FulfillReservationResponse(fulfilled, borrowing));

        mockMvc.perform(put("/api/reservations/200/fulfill"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reservation.status").value("FULFILLED"))
                .andExpect(jsonPath("$.borrowing.id").value(100))
                .andExpect(jsonPath("$.borrowing.status").value("ISSUED"));
    }

    @Test
    @WithMockUser(username = "student@library.org", roles = "STUDENT")
    void studentCannotFulfillReservation() throws Exception {
        mockMvc.perform(put("/api/reservations/200/fulfill"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin@library.org", roles = "ADMIN")
    void getMissingReservationReturnsNotFound() throws Exception {
        when(reservationService.getReservationById(404L, "admin@library.org", true))
                .thenThrow(new ResourceNotFoundException("Reservation not found with id: 404"));

        mockMvc.perform(get("/api/reservations/404"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    private ReservationResponse sampleReservation(Long id, ReservationStatus status) {
        return new ReservationResponse(
                id,
                30L,
                "Clean Code",
                "978-0132350884",
                20L,
                "Stu One",
                "student@library.org",
                LocalDate.now(),
                LocalDate.now().plusDays(7),
                status,
                Instant.now(),
                Instant.now()
        );
    }
}
