export type UserRole = "ADMIN" | "LIBRARIAN" | "STUDENT";

export type BorrowingStatus = "ISSUED" | "RETURN_REQUESTED" | "RETURNED" | "OVERDUE";

export type ReservationStatus = "PENDING" | "FULFILLED" | "CANCELLED" | "EXPIRED";

export type FinePaymentStatus = "NONE" | "UNPAID" | "PAID";

export type PaymentProvider = "RAZORPAY" | "OFFLINE_CASH";

export type PaymentTransactionStatus = "CREATED" | "CAPTURED" | "FAILED" | "CANCELLED";

export interface ApiErrorResponse {
  timestamp: string;
  status: number;
  error: string;
  message: string;
  path: string;
  validationErrors?: Record<string, string>;
}

export interface HealthResponse {
  status: string;
  application: string;
  timestamp: string;
}

export interface UserResponse {
  id: number;
  fullName: string;
  email: string;
  usn?: string | null;
  usnProvisional?: boolean;
  mustChangePassword?: boolean;
  role: UserRole;
  createdAt: string;
  updatedAt: string;
}

export interface CreateUserRequest {
  fullName: string;
  email: string;
  password: string;
  role: UserRole;
  usn?: string | null;
  usnProvisional?: boolean;
  mustChangePassword?: boolean;
}

export interface ResetPasswordRequest {
  password: string;
}

export interface MessageResponse {
  message: string;
  timestamp: string;
}

export interface BookResponse {
  id: number;
  title: string;
  author: string;
  isbn: string;
  publisher: string | null;
  category: string | null;
  totalCopies: number;
  availableCopies: number;
  createdAt: string;
  updatedAt: string;
}

export interface CreateBookRequest {
  title: string;
  author: string;
  isbn: string;
  publisher?: string;
  category?: string;
  totalCopies: number;
  availableCopies: number;
}

export type UpdateBookRequest = CreateBookRequest;

export interface IssueBookRequest {
  bookId: number;
  studentId: number;
  dueDate?: string;
}

export interface BorrowingResponse {
  id: number;
  bookId: number;
  bookTitle: string;
  bookIsbn: string;
  studentId: number;
  studentName: string;
  studentEmail: string;
  issuedById: number;
  issuedByName: string;
  issueDate: string;
  dueDate: string;
  returnDate: string | null;
  status: BorrowingStatus;
  createdAt: string;
  updatedAt: string;
  returnRequestDate: string | null;
  returnRequestedAt: string | null;
  returnApprovedAt: string | null;
  returnApprovedById: number | null;
  returnApprovedByName: string | null;
  overdueDays: number;
  fineAmount: number;
  finePaymentStatus: FinePaymentStatus;
}

export interface CreateReservationRequest {
  bookId: number;
  expiryDate?: string;
}

export interface ReservationResponse {
  id: number;
  bookId: number;
  bookTitle: string;
  bookIsbn: string;
  studentId: number;
  studentName: string;
  studentEmail: string;
  reservationDate: string;
  expiryDate: string;
  status: ReservationStatus;
  createdAt: string;
  updatedAt: string;
}

export interface FulfillReservationResponse {
  reservation: ReservationResponse;
  borrowing: BorrowingResponse;
}

export interface FineResponse {
  borrowingId: number;
  studentId: number;
  studentName: string;
  studentEmail: string;
  bookId: number;
  bookTitle: string;
  bookIsbn: string;
  issueDate: string;
  dueDate: string;
  returnDate: string | null;
  overdueDays: number;
  fineAmount: number;
  paymentStatus: FinePaymentStatus;
  fineCalculatedAt: string | null;
  returnRequestDate: string | null;
  returnRequestedAt: string | null;
  returnApprovedAt: string | null;
  borrowingStatus: BorrowingStatus | null;
}

export interface FineSummaryResponse {
  dailyFineRate: number;
  totalFineRecords: number;
  unpaidCount: number;
  paidCount: number;
  totalFineAmount: number;
  totalUnpaidAmount: number;
  totalPaidAmount: number;
}

export interface NotificationRunResponse {
  smtpConfigured: boolean;
  dueSoonRemindersSent: number;
  overdueNoticesSent: number;
  skippedCount: number;
}

export interface AuthProfileResponse {
  id: number;
  fullName: string;
  email: string;
  usn: string | null;
  usnProvisional: boolean;
  role: UserRole;
  mustChangePassword: boolean;
}

export interface ChangePasswordRequest {
  currentPassword: string;
  newPassword: string;
  confirmPassword: string;
}

export interface AuthSession {
  userId: number | null;
  fullName: string;
  email: string;
  usn: string | null;
  usnProvisional: boolean;
  mustChangePassword: boolean;
  role: UserRole;
  authHeader: string;
}

export interface CreateRazorpayOrderRequest {
  borrowingId: number;
}

export interface RazorpayOrderResponse {
  transactionId: number;
  borrowingId: number;
  razorpayOrderId: string;
  keyId: string;
  amountPaise: number;
  amountInr: number;
  currency: string;
  studentName: string;
  studentEmail: string;
  bookTitle: string;
  status: PaymentTransactionStatus;
}

export interface VerifyRazorpayPaymentRequest {
  borrowingId: number;
  razorpayOrderId: string;
  razorpayPaymentId: string;
  razorpaySignature: string;
}

export interface PaymentTransactionResponse {
  id: number;
  borrowingId: number;
  studentId: number;
  studentName: string;
  bookTitle: string;
  provider: PaymentProvider;
  razorpayOrderId: string | null;
  razorpayPaymentId: string | null;
  amountPaise: number;
  amountInr: number;
  currency: string;
  paymentMethod: string | null;
  status: PaymentTransactionStatus;
  failureReason: string | null;
  verifiedAt: string | null;
  createdAt: string;
}
