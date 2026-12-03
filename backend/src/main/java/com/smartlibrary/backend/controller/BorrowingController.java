package com.smartlibrary.backend.controller;

import com.smartlibrary.backend.dto.BorrowingResponse;
import com.smartlibrary.backend.dto.IssueBookRequest;
import com.smartlibrary.backend.service.BorrowingService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST controller for Book Issue & Return Management endpoints.
 */
@RestController
@RequestMapping("/api/borrowings")
public class BorrowingController {

    private final BorrowingService borrowingService;

    public BorrowingController(BorrowingService borrowingService) {
        this.borrowingService = borrowingService;
    }

    @PostMapping("/issue")
    @PreAuthorize("hasAnyRole('ADMIN', 'LIBRARIAN')")
    public ResponseEntity<BorrowingResponse> issueBook(
            @Valid @RequestBody IssueBookRequest request,
            Authentication authentication
    ) {
        BorrowingResponse response = borrowingService.issueBook(request, authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/{id}/return")
    @PreAuthorize("hasAnyRole('ADMIN', 'LIBRARIAN')")
    public ResponseEntity<BorrowingResponse> returnBook(@PathVariable Long id) {
        return ResponseEntity.ok(borrowingService.returnBook(id));
    }

    @PostMapping("/{id}/request-return")
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<BorrowingResponse> requestReturn(
            @PathVariable Long id,
            Authentication authentication
    ) {
        return ResponseEntity.ok(borrowingService.requestReturn(id, authentication.getName()));
    }

    @PostMapping("/{id}/approve-return")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<BorrowingResponse> approveReturn(
            @PathVariable Long id,
            Authentication authentication
    ) {
        return ResponseEntity.ok(borrowingService.approveReturn(id, authentication.getName()));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'LIBRARIAN')")
    public ResponseEntity<List<BorrowingResponse>> getAllBorrowings() {
        return ResponseEntity.ok(borrowingService.getAllBorrowings());
    }

    @GetMapping("/return-requests")
    @PreAuthorize("hasAnyRole('ADMIN', 'LIBRARIAN')")
    public ResponseEntity<List<BorrowingResponse>> getReturnRequests() {
        return ResponseEntity.ok(borrowingService.getReturnRequests());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'LIBRARIAN', 'STUDENT')")
    public ResponseEntity<BorrowingResponse> getBorrowingById(
            @PathVariable Long id,
            Authentication authentication
    ) {
        return ResponseEntity.ok(
                borrowingService.getBorrowingById(id, authentication.getName(), isStaff(authentication))
        );
    }

    @GetMapping("/student/{studentId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'LIBRARIAN', 'STUDENT')")
    public ResponseEntity<List<BorrowingResponse>> getStudentBorrowings(
            @PathVariable Long studentId,
            Authentication authentication
    ) {
        return ResponseEntity.ok(
                borrowingService.getStudentBorrowings(studentId, authentication.getName(), isStaff(authentication))
        );
    }

    @GetMapping("/overdue")
    @PreAuthorize("hasAnyRole('ADMIN', 'LIBRARIAN')")
    public ResponseEntity<List<BorrowingResponse>> getOverdueBorrowings() {
        return ResponseEntity.ok(borrowingService.getOverdueBorrowings());
    }

    private boolean isStaff(Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority())
                        || "ROLE_LIBRARIAN".equals(authority.getAuthority()));
    }
}
