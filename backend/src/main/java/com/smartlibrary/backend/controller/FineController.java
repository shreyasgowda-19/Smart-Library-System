package com.smartlibrary.backend.controller;

import com.smartlibrary.backend.dto.FineResponse;
import com.smartlibrary.backend.dto.FineSummaryResponse;
import com.smartlibrary.backend.service.FineService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST controller for Fine Calculation and Fine Management endpoints.
 */
@RestController
@RequestMapping("/api/fines")
public class FineController {

    private final FineService fineService;

    public FineController(FineService fineService) {
        this.fineService = fineService;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'LIBRARIAN')")
    public ResponseEntity<List<FineResponse>> getAllFines() {
        return ResponseEntity.ok(fineService.getAllFines());
    }

    @GetMapping("/student/{studentId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'LIBRARIAN', 'STUDENT')")
    public ResponseEntity<List<FineResponse>> getStudentFines(
            @PathVariable Long studentId,
            Authentication authentication
    ) {
        return ResponseEntity.ok(
                fineService.getStudentFines(studentId, authentication.getName(), isStaff(authentication))
        );
    }

    @GetMapping("/summary")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<FineSummaryResponse> getFineSummary() {
        return ResponseEntity.ok(fineService.getFineSummary());
    }

    @PutMapping("/{borrowingId}/pay")
    @PreAuthorize("hasAnyRole('ADMIN', 'LIBRARIAN')")
    public ResponseEntity<FineResponse> markFineAsPaid(@PathVariable Long borrowingId) {
        return ResponseEntity.ok(fineService.markFineAsPaid(borrowingId));
    }

    private boolean isStaff(Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority())
                        || "ROLE_LIBRARIAN".equals(authority.getAuthority()));
    }
}
