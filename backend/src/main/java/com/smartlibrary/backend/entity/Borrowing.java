package com.smartlibrary.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;

/**
 * JPA entity representing a book issue/return borrowing record in Supabase PostgreSQL.
 */
@Entity
@Table(
        name = "borrowings",
        indexes = {
                @Index(name = "idx_borrowings_book_id", columnList = "book_id"),
                @Index(name = "idx_borrowings_student_id", columnList = "student_id"),
                @Index(name = "idx_borrowings_status", columnList = "status"),
                @Index(name = "idx_borrowings_due_date", columnList = "due_date"),
                @Index(name = "idx_borrowings_fine_payment_status", columnList = "fine_payment_status"),
                @Index(name = "idx_borrowings_return_request_date", columnList = "return_request_date"),
                @Index(name = "idx_borrowings_return_approved_by_id", columnList = "return_approved_by_id")
        }
)
public class Borrowing {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "book_id", nullable = false, foreignKey = @ForeignKey(name = "fk_borrowings_book"))
    private Book book;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false, foreignKey = @ForeignKey(name = "fk_borrowings_student"))
    private User student;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "issued_by_id", nullable = false, foreignKey = @ForeignKey(name = "fk_borrowings_issued_by"))
    private User issuedBy;

    @Column(name = "issue_date", nullable = false)
    private LocalDate issueDate;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Column(name = "return_date")
    private LocalDate returnDate;

    @Column(name = "return_request_date")
    private LocalDate returnRequestDate;

    @Column(name = "return_requested_at")
    private Instant returnRequestedAt;

    @Column(name = "return_approved_at")
    private Instant returnApprovedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "return_approved_by_id", foreignKey = @ForeignKey(name = "fk_borrowings_return_approved_by"))
    private User returnApprovedBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private BorrowingStatus status;

    @Column(name = "fine_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal fineAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    @Enumerated(EnumType.STRING)
    @Column(name = "fine_payment_status", nullable = false, length = 20)
    private FinePaymentStatus finePaymentStatus = FinePaymentStatus.NONE;

    @Column(name = "fine_calculated_at")
    private Instant fineCalculatedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public Borrowing() {
    }

    public Borrowing(
            Book book,
            User student,
            User issuedBy,
            LocalDate issueDate,
            LocalDate dueDate,
            BorrowingStatus status
    ) {
        this.book = book;
        this.student = student;
        this.issuedBy = issuedBy;
        this.issueDate = issueDate;
        this.dueDate = dueDate;
        this.status = status;
    }

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
        if (this.fineAmount == null) {
            this.fineAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        if (this.finePaymentStatus == null) {
            this.finePaymentStatus = FinePaymentStatus.NONE;
        }
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Book getBook() {
        return book;
    }

    public void setBook(Book book) {
        this.book = book;
    }

    public User getStudent() {
        return student;
    }

    public void setStudent(User student) {
        this.student = student;
    }

    public User getIssuedBy() {
        return issuedBy;
    }

    public void setIssuedBy(User issuedBy) {
        this.issuedBy = issuedBy;
    }

    public LocalDate getIssueDate() {
        return issueDate;
    }

    public void setIssueDate(LocalDate issueDate) {
        this.issueDate = issueDate;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public void setDueDate(LocalDate dueDate) {
        this.dueDate = dueDate;
    }

    public LocalDate getReturnDate() {
        return returnDate;
    }

    public void setReturnDate(LocalDate returnDate) {
        this.returnDate = returnDate;
    }

    public LocalDate getReturnRequestDate() {
        return returnRequestDate;
    }

    public void setReturnRequestDate(LocalDate returnRequestDate) {
        this.returnRequestDate = returnRequestDate;
    }

    public Instant getReturnRequestedAt() {
        return returnRequestedAt;
    }

    public void setReturnRequestedAt(Instant returnRequestedAt) {
        this.returnRequestedAt = returnRequestedAt;
    }

    public Instant getReturnApprovedAt() {
        return returnApprovedAt;
    }

    public void setReturnApprovedAt(Instant returnApprovedAt) {
        this.returnApprovedAt = returnApprovedAt;
    }

    public User getReturnApprovedBy() {
        return returnApprovedBy;
    }

    public void setReturnApprovedBy(User returnApprovedBy) {
        this.returnApprovedBy = returnApprovedBy;
    }

    public BorrowingStatus getStatus() {
        return status;
    }

    public void setStatus(BorrowingStatus status) {
        this.status = status;
    }

    public BigDecimal getFineAmount() {
        return fineAmount;
    }

    public void setFineAmount(BigDecimal fineAmount) {
        this.fineAmount = fineAmount;
    }

    public FinePaymentStatus getFinePaymentStatus() {
        return finePaymentStatus;
    }

    public void setFinePaymentStatus(FinePaymentStatus finePaymentStatus) {
        this.finePaymentStatus = finePaymentStatus;
    }

    public Instant getFineCalculatedAt() {
        return fineCalculatedAt;
    }

    public void setFineCalculatedAt(Instant fineCalculatedAt) {
        this.fineCalculatedAt = fineCalculatedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
