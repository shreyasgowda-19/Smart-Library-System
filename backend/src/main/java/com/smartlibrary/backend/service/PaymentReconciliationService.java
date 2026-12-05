package com.smartlibrary.backend.service;

import com.smartlibrary.backend.dto.PaymentReconciliationResponse;
import com.smartlibrary.backend.dto.ResolveReconciliationRequest;
import com.smartlibrary.backend.entity.PaymentReconciliation;
import com.smartlibrary.backend.entity.ReconciliationStatus;
import com.smartlibrary.backend.entity.User;
import com.smartlibrary.backend.entity.UserRole;
import com.smartlibrary.backend.exception.InvalidPaymentVerificationException;
import com.smartlibrary.backend.exception.ResourceNotFoundException;
import com.smartlibrary.backend.repository.PaymentReconciliationRepository;
import com.smartlibrary.backend.repository.UserRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

/**
 * Admin-only service for reviewing and resolving payment reconciliation cases.
 * Never alters Borrowing finePaymentStatus or records unverified automated refunds.
 */
@Service
public class PaymentReconciliationService {

    private static final int MAX_NOTES_LENGTH = 500;

    private final PaymentReconciliationRepository paymentReconciliationRepository;
    private final UserRepository userRepository;

    public PaymentReconciliationService(
            PaymentReconciliationRepository paymentReconciliationRepository,
            UserRepository userRepository
    ) {
        this.paymentReconciliationRepository = paymentReconciliationRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public List<PaymentReconciliationResponse> listReconciliations(List<ReconciliationStatus> statuses) {
        List<PaymentReconciliation> records = (statuses != null && !statuses.isEmpty())
                ? paymentReconciliationRepository.findByStatusInOrderByIdDesc(statuses)
                : paymentReconciliationRepository.findAllByOrderByIdDesc();
        return records.stream().map(PaymentReconciliationResponse::from).toList();
    }

    @Transactional
    public PaymentReconciliationResponse resolveReconciliation(
            Long reconciliationId,
            ResolveReconciliationRequest request,
            String adminEmail
    ) {
        User admin = findAuthenticatedAdminOrThrow(adminEmail);
        PaymentReconciliation reconciliation = paymentReconciliationRepository.findByIdForUpdate(reconciliationId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Payment reconciliation record not found with id: " + reconciliationId));

        ReconciliationStatus targetStatus = request.status();
        String combinedNotes = buildNotes(request.manualReferenceId(), request.resolutionNotes());

        if (targetStatus == ReconciliationStatus.MANUALLY_REPORTED_REFUND
                || targetStatus == ReconciliationStatus.RESOLVED_NO_ACTION) {
            if (isBlank(combinedNotes)) {
                throw new InvalidPaymentVerificationException(
                        "Resolution notes are required when marking reconciliation as " + targetStatus);
            }
            reconciliation.setResolutionNotes(combinedNotes);
            reconciliation.setResolvedBy(admin);
            reconciliation.setResolvedAt(Instant.now());
        } else {
            if (!isBlank(combinedNotes)) {
                reconciliation.setResolutionNotes(combinedNotes);
            }
            reconciliation.setResolvedBy(null);
            reconciliation.setResolvedAt(null);
        }

        reconciliation.setStatus(targetStatus);
        PaymentReconciliation saved = paymentReconciliationRepository.save(reconciliation);
        return PaymentReconciliationResponse.from(saved);
    }

    private User findAuthenticatedAdminOrThrow(String email) {
        if (isBlank(email)) {
            throw new AccessDeniedException("Authenticated admin user is required");
        }
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with email: " + normalizedEmail));
        if (user.getRole() != UserRole.ADMIN) {
            throw new AccessDeniedException("Only ADMIN accounts can review or resolve payment reconciliations");
        }
        return user;
    }

    private static String buildNotes(String manualReferenceId, String resolutionNotes) {
        String ref = trimToNull(manualReferenceId);
        String notes = trimToNull(resolutionNotes);
        if (ref == null && notes == null) {
            return null;
        }
        String combined = ref != null
                ? "[Ref: " + ref + "]" + (notes != null ? " " + notes : "")
                : notes;
        return combined.length() > MAX_NOTES_LENGTH ? combined.substring(0, MAX_NOTES_LENGTH) : combined;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
