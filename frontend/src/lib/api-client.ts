import type {
  ApiErrorResponse,
  AuthProfileResponse,
  BookResponse,
  BorrowingResponse,
  ChangePasswordRequest,
  CreateBookRequest,
  CreateRazorpayOrderRequest,
  CreateReservationRequest,
  CreateUserRequest,
  FineResponse,
  FineSummaryResponse,
  FulfillReservationResponse,
  HealthResponse,
  IssueBookRequest,
  MessageResponse,
  NotificationRunResponse,
  PaymentTransactionResponse,
  RazorpayOrderResponse,
  ReservationResponse,
  ResetPasswordRequest,
  UpdateBookRequest,
  UserResponse,
  UserRole,
  VerifyRazorpayPaymentRequest,
} from "@/types/library";

export const API_BASE_URL =
  process.env.NEXT_PUBLIC_API_BASE_URL?.replace(/\/+$/, "") || "http://localhost:8080";

export class ApiError extends Error {
  status: number;
  validationErrors: Record<string, string>;

  constructor(
    status: number,
    message: string,
    validationErrors: Record<string, string> = {}
  ) {
    super(message);
    this.name = "ApiError";
    this.status = status;
    this.validationErrors = validationErrors;
  }
}

export function createBasicAuthHeader(email: string, password: string): string {
  const credentials = `${email.trim()}:${password}`;
  const bytes = new TextEncoder().encode(credentials);
  let binary = "";
  for (const byte of bytes) {
    binary += String.fromCharCode(byte);
  }
  return `Basic ${btoa(binary)}`;
}

export function getErrorMessage(error: unknown, fallback = "Something went wrong"): string {
  if (error instanceof ApiError) {
    const validationValues = Object.values(error.validationErrors);
    if (validationValues.length > 0) {
      return `${error.message}: ${validationValues.join(", ")}`;
    }
    return error.message;
  }
  if (error instanceof Error) {
    return error.message;
  }
  return fallback;
}

interface RequestOptions {
  method?: "GET" | "POST" | "PUT" | "DELETE";
  authHeader?: string;
  body?: unknown;
}

async function apiRequest<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const { method = "GET", authHeader, body } = options;

  const headers: Record<string, string> = {
    Accept: "application/json",
  };
  if (authHeader) {
    headers.Authorization = authHeader;
  }
  if (body !== undefined) {
    headers["Content-Type"] = "application/json";
  }

  let response: Response;
  try {
    response = await fetch(`${API_BASE_URL}${path}`, {
      method,
      headers,
      body: body !== undefined ? JSON.stringify(body) : undefined,
      cache: "no-store",
    });
  } catch {
    throw new ApiError(
      0,
      `Unable to connect to the backend at ${API_BASE_URL}. Ensure the Spring Boot server is running.`
    );
  }

  if (response.status === 204) {
    return undefined as T;
  }

  const text = await response.text();
  let parsed: unknown = null;
  if (text) {
    try {
      parsed = JSON.parse(text);
    } catch {
      parsed = null;
    }
  }

  if (!response.ok) {
    const errorBody = parsed as Partial<ApiErrorResponse> | null;
    const defaultMessage =
      response.status === 401
        ? "Invalid email or password."
        : response.status === 403
          ? "You do not have permission to perform this action."
          : `Request failed with status ${response.status}`;

    throw new ApiError(
      response.status,
      errorBody?.message || defaultMessage,
      errorBody?.validationErrors ?? {}
    );
  }

  return parsed as T;
}

export const healthApi = {
  check: () => apiRequest<HealthResponse>("/api/health"),
};

export const usersApi = {
  getAll: (authHeader: string, role?: UserRole) =>
    apiRequest<UserResponse[]>(role ? `/api/users?role=${encodeURIComponent(role)}` : "/api/users", {
      authHeader,
    }),
  getById: (authHeader: string, id: number) =>
    apiRequest<UserResponse>(`/api/users/${id}`, { authHeader }),
  create: (authHeader: string, payload: CreateUserRequest) =>
    apiRequest<UserResponse>("/api/users", {
      method: "POST",
      authHeader,
      body: payload,
    }),
  resetPassword: (authHeader: string, id: number, payload: ResetPasswordRequest) =>
    apiRequest<MessageResponse>(`/api/users/${id}/password`, {
      method: "PUT",
      authHeader,
      body: payload,
    }),
};

export const booksApi = {
  getAll: (authHeader: string) =>
    apiRequest<BookResponse[]>("/api/books", { authHeader }),
  getAvailable: (authHeader: string) =>
    apiRequest<BookResponse[]>("/api/books/available", { authHeader }),
  search: (authHeader: string, query: string) =>
    apiRequest<BookResponse[]>(`/api/books/search?query=${encodeURIComponent(query)}`, {
      authHeader,
    }),
  getById: (authHeader: string, id: number) =>
    apiRequest<BookResponse>(`/api/books/${id}`, { authHeader }),
  create: (authHeader: string, payload: CreateBookRequest) =>
    apiRequest<BookResponse>("/api/books", {
      method: "POST",
      authHeader,
      body: payload,
    }),
  update: (authHeader: string, id: number, payload: UpdateBookRequest) =>
    apiRequest<BookResponse>(`/api/books/${id}`, {
      method: "PUT",
      authHeader,
      body: payload,
    }),
  remove: (authHeader: string, id: number) =>
    apiRequest<void>(`/api/books/${id}`, {
      method: "DELETE",
      authHeader,
    }),
};

export const borrowingsApi = {
  getAll: (authHeader: string) =>
    apiRequest<BorrowingResponse[]>("/api/borrowings", { authHeader }),
  getOverdue: (authHeader: string) =>
    apiRequest<BorrowingResponse[]>("/api/borrowings/overdue", { authHeader }),
  getReturnRequests: (authHeader: string) =>
    apiRequest<BorrowingResponse[]>("/api/borrowings/return-requests", { authHeader }),
  getByStudent: (authHeader: string, studentId: number) =>
    apiRequest<BorrowingResponse[]>(`/api/borrowings/student/${studentId}`, { authHeader }),
  getById: (authHeader: string, id: number) =>
    apiRequest<BorrowingResponse>(`/api/borrowings/${id}`, { authHeader }),
  issue: (authHeader: string, payload: IssueBookRequest) =>
    apiRequest<BorrowingResponse>("/api/borrowings/issue", {
      method: "POST",
      authHeader,
      body: payload,
    }),
  returnBook: (authHeader: string, id: number) =>
    apiRequest<BorrowingResponse>(`/api/borrowings/${id}/return`, {
      method: "POST",
      authHeader,
    }),
  requestReturn: (authHeader: string, id: number) =>
    apiRequest<BorrowingResponse>(`/api/borrowings/${id}/request-return`, {
      method: "POST",
      authHeader,
    }),
  approveReturn: (authHeader: string, id: number) =>
    apiRequest<BorrowingResponse>(`/api/borrowings/${id}/approve-return`, {
      method: "POST",
      authHeader,
    }),
};

export const reservationsApi = {
  getAll: (authHeader: string) =>
    apiRequest<ReservationResponse[]>("/api/reservations", { authHeader }),
  getPending: (authHeader: string) =>
    apiRequest<ReservationResponse[]>("/api/reservations/pending", { authHeader }),
  getByStudent: (authHeader: string, studentId: number) =>
    apiRequest<ReservationResponse[]>(`/api/reservations/student/${studentId}`, { authHeader }),
  create: (authHeader: string, payload: CreateReservationRequest) =>
    apiRequest<ReservationResponse>("/api/reservations", {
      method: "POST",
      authHeader,
      body: payload,
    }),
  cancel: (authHeader: string, id: number) =>
    apiRequest<ReservationResponse>(`/api/reservations/${id}/cancel`, {
      method: "PUT",
      authHeader,
    }),
  fulfill: (authHeader: string, id: number) =>
    apiRequest<FulfillReservationResponse>(`/api/reservations/${id}/fulfill`, {
      method: "PUT",
      authHeader,
    }),
};

export const finesApi = {
  getAll: (authHeader: string) =>
    apiRequest<FineResponse[]>("/api/fines", { authHeader }),
  getByStudent: (authHeader: string, studentId: number) =>
    apiRequest<FineResponse[]>(`/api/fines/student/${studentId}`, { authHeader }),
  getSummary: (authHeader: string) =>
    apiRequest<FineSummaryResponse>("/api/fines/summary", { authHeader }),
  markPaid: (authHeader: string, borrowingId: number) =>
    apiRequest<FineResponse>(`/api/fines/${borrowingId}/pay`, {
      method: "PUT",
      authHeader,
    }),
};

export const paymentsApi = {
  createRazorpayOrder: (authHeader: string, payload: CreateRazorpayOrderRequest) =>
    apiRequest<RazorpayOrderResponse>("/api/payments/razorpay/order", {
      method: "POST",
      authHeader,
      body: payload,
    }),
  verifyRazorpayPayment: (authHeader: string, payload: VerifyRazorpayPaymentRequest) =>
    apiRequest<PaymentTransactionResponse>("/api/payments/razorpay/verify", {
      method: "POST",
      authHeader,
      body: payload,
    }),
};

export const authApi = {
  me: (authHeader: string) =>
    apiRequest<AuthProfileResponse>("/api/auth/me", { authHeader }),
  changePassword: (authHeader: string, payload: ChangePasswordRequest) =>
    apiRequest<AuthProfileResponse>("/api/auth/change-password", {
      method: "POST",
      authHeader,
      body: payload,
    }),
};

export const notificationsApi = {
  trigger: (authHeader: string) =>
    apiRequest<NotificationRunResponse>("/api/notifications/trigger", {
      method: "POST",
      authHeader,
    }),
};
