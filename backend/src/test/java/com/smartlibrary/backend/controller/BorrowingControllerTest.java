package com.smartlibrary.backend.controller;

import com.smartlibrary.backend.config.CorsConfig;
import com.smartlibrary.backend.dto.BorrowingResponse;
import com.smartlibrary.backend.dto.IssueBookRequest;
import com.smartlibrary.backend.entity.BorrowingStatus;
import com.smartlibrary.backend.exception.BookUnavailableException;
import com.smartlibrary.backend.exception.BorrowingAlreadyReturnedException;
import com.smartlibrary.backend.exception.GlobalExceptionHandler;
import com.smartlibrary.backend.exception.InvalidBorrowingOperationException;
import com.smartlibrary.backend.exception.ResourceNotFoundException;
import com.smartlibrary.backend.security.SecurityConfig;
import com.smartlibrary.backend.service.BorrowingService;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(BorrowingController.class)
@Import({SecurityConfig.class, CorsConfig.class, GlobalExceptionHandler.class})
class BorrowingControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private BorrowingService borrowingService;

    private static final String ISSUE_PAYLOAD = """
            {
              "bookId": 30,
              "studentId": 20
            }
            """;

    @Test
    @WithMockUser(username = "librarian@library.org", roles = "LIBRARIAN")
    void issueBookAsLibrarianReturnsCreated() throws Exception {
        BorrowingResponse response = sampleBorrowing(100L, BorrowingStatus.ISSUED, null);
        when(borrowingService.issueBook(any(IssueBookRequest.class), eq("librarian@library.org")))
                .thenReturn(response);

        mockMvc.perform(post("/api/borrowings/issue")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ISSUE_PAYLOAD))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(100))
                .andExpect(jsonPath("$.status").value("ISSUED"));
    }

    @Test
    @WithMockUser(username = "student@library.org", roles = "STUDENT")
    void issueBookAsStudentReturnsForbidden() throws Exception {
        mockMvc.perform(post("/api/borrowings/issue")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ISSUE_PAYLOAD))
                .andExpect(status().isForbidden());
    }

    @Test
    void issueBookUnauthenticatedReturnsUnauthorized() throws Exception {
        mockMvc.perform(post("/api/borrowings/issue")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ISSUE_PAYLOAD))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = "admin@library.org", roles = "ADMIN")
    void issueBookWhenUnavailableReturnsConflict() throws Exception {
        when(borrowingService.issueBook(any(IssueBookRequest.class), eq("admin@library.org")))
                .thenThrow(new BookUnavailableException("No available copies remaining"));

        mockMvc.perform(post("/api/borrowings/issue")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ISSUE_PAYLOAD))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    @WithMockUser(username = "admin@library.org", roles = "ADMIN")
    void returnBookAsAdminReturnsOk() throws Exception {
        BorrowingResponse response = sampleBorrowing(100L, BorrowingStatus.RETURNED, LocalDate.now());
        when(borrowingService.returnBook(100L)).thenReturn(response);

        mockMvc.perform(post("/api/borrowings/100/return"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURNED"))
                .andExpect(jsonPath("$.returnDate").isNotEmpty());
    }

    @Test
    @WithMockUser(username = "librarian@library.org", roles = "LIBRARIAN")
    void duplicateReturnReturnsConflict() throws Exception {
        when(borrowingService.returnBook(100L))
                .thenThrow(new BorrowingAlreadyReturnedException("Borrowing record 100 has already been returned"));

        mockMvc.perform(post("/api/borrowings/100/return"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    @WithMockUser(username = "student@library.org", roles = "STUDENT")
    void requestReturnAsStudentReturnsOk() throws Exception {
        BorrowingResponse response = sampleBorrowing(100L, BorrowingStatus.RETURN_REQUESTED, null);
        when(borrowingService.requestReturn(100L, "student@library.org")).thenReturn(response);

        mockMvc.perform(post("/api/borrowings/100/request-return"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURN_REQUESTED"));
    }

    @Test
    @WithMockUser(username = "librarian@library.org", roles = "LIBRARIAN")
    void requestReturnAsLibrarianReturnsForbidden() throws Exception {
        mockMvc.perform(post("/api/borrowings/100/request-return"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin@library.org", roles = "ADMIN")
    void approveReturnAsAdminReturnsOk() throws Exception {
        BorrowingResponse response = sampleBorrowing(100L, BorrowingStatus.RETURNED, LocalDate.now());
        when(borrowingService.approveReturn(100L, "admin@library.org")).thenReturn(response);

        mockMvc.perform(post("/api/borrowings/100/approve-return"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURNED"));
    }

    @Test
    @WithMockUser(username = "librarian@library.org", roles = "LIBRARIAN")
    void approveReturnAsLibrarianReturnsForbidden() throws Exception {
        mockMvc.perform(post("/api/borrowings/100/approve-return"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "student@library.org", roles = "STUDENT")
    void approveReturnAsStudentReturnsForbidden() throws Exception {
        mockMvc.perform(post("/api/borrowings/100/approve-return"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin@library.org", roles = "ADMIN")
    void approveReturnWithUnpaidFineReturnsBadRequest() throws Exception {
        when(borrowingService.approveReturn(100L, "admin@library.org"))
                .thenThrow(new InvalidBorrowingOperationException("Overdue fine of ₹15.00 must be marked PAID before approving return"));

        mockMvc.perform(post("/api/borrowings/100/approve-return"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    @WithMockUser(username = "librarian@library.org", roles = "LIBRARIAN")
    void getReturnRequestsAsLibrarianReturnsOk() throws Exception {
        when(borrowingService.getReturnRequests())
                .thenReturn(List.of(sampleBorrowing(100L, BorrowingStatus.RETURN_REQUESTED, null)));

        mockMvc.perform(get("/api/borrowings/return-requests"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("RETURN_REQUESTED"));
    }

    @Test
    @WithMockUser(username = "student@library.org", roles = "STUDENT")
    void getReturnRequestsAsStudentReturnsForbidden() throws Exception {
        mockMvc.perform(get("/api/borrowings/return-requests"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "student@library.org", roles = "STUDENT")
    void returnBookAsStudentReturnsForbidden() throws Exception {
        mockMvc.perform(post("/api/borrowings/100/return"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin@library.org", roles = "ADMIN")
    void getAllBorrowingsAsAdminReturnsOk() throws Exception {
        when(borrowingService.getAllBorrowings())
                .thenReturn(List.of(sampleBorrowing(100L, BorrowingStatus.ISSUED, null)));

        mockMvc.perform(get("/api/borrowings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(100));
    }

    @Test
    @WithMockUser(username = "student@library.org", roles = "STUDENT")
    void getAllBorrowingsAndOverdueAsStudentReturnForbidden() throws Exception {
        mockMvc.perform(get("/api/borrowings"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/borrowings/overdue"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "librarian@library.org", roles = "LIBRARIAN")
    void getOverdueBorrowingsAsLibrarianReturnsOk() throws Exception {
        when(borrowingService.getOverdueBorrowings())
                .thenReturn(List.of(sampleBorrowing(101L, BorrowingStatus.OVERDUE, null)));

        mockMvc.perform(get("/api/borrowings/overdue"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("OVERDUE"));
    }

    @Test
    @WithMockUser(username = "student@library.org", roles = "STUDENT")
    void studentCanViewOwnBorrowingHistory() throws Exception {
        when(borrowingService.getStudentBorrowings(20L, "student@library.org", false))
                .thenReturn(List.of(sampleBorrowing(100L, BorrowingStatus.ISSUED, null)));

        mockMvc.perform(get("/api/borrowings/student/20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].studentId").value(20));
    }

    @Test
    @WithMockUser(username = "student@library.org", roles = "STUDENT")
    void studentCannotViewAnotherStudentsBorrowingHistory() throws Exception {
        when(borrowingService.getStudentBorrowings(21L, "student@library.org", false))
                .thenThrow(new AccessDeniedException("Students can only view their own borrowing history"));

        mockMvc.perform(get("/api/borrowings/student/21"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin@library.org", roles = "ADMIN")
    void getMissingBorrowingReturnsNotFound() throws Exception {
        when(borrowingService.getBorrowingById(404L, "admin@library.org", true))
                .thenThrow(new ResourceNotFoundException("Borrowing record not found with id: 404"));

        mockMvc.perform(get("/api/borrowings/404"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    @WithMockUser(username = "admin@library.org", roles = "ADMIN")
    void adminCanViewAnyStudentsBorrowingHistory() throws Exception {
        when(borrowingService.getStudentBorrowings(20L, "admin@library.org", true))
                .thenReturn(List.of(sampleBorrowing(100L, BorrowingStatus.ISSUED, null)));

        mockMvc.perform(get("/api/borrowings/student/20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].studentId").value(20));
    }

    @Test
    @WithMockUser(username = "student@library.org", roles = "STUDENT")
    void studentCanViewOwnBorrowingByIdAndIsDeniedOthers() throws Exception {
        when(borrowingService.getBorrowingById(100L, "student@library.org", false))
                .thenReturn(sampleBorrowing(100L, BorrowingStatus.ISSUED, null));
        when(borrowingService.getBorrowingById(101L, "student@library.org", false))
                .thenThrow(new AccessDeniedException("Students can only view their own borrowing records"));

        mockMvc.perform(get("/api/borrowings/100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(100));

        mockMvc.perform(get("/api/borrowings/101"))
                .andExpect(status().isForbidden());
    }

    private BorrowingResponse sampleBorrowing(Long id, BorrowingStatus status, LocalDate returnDate) {
        return new BorrowingResponse(
                id,
                30L,
                "Clean Code",
                "978-0132350884",
                20L,
                "Stu User",
                "student@library.org",
                10L,
                "Lib User",
                LocalDate.now(),
                LocalDate.now().plusDays(14),
                returnDate,
                status,
                Instant.now(),
                Instant.now()
        );
    }
}
