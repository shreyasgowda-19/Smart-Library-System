"use client";

import React, { useCallback, useEffect, useState } from "react";
import {
  BookOpen,
  CalendarClock,
  History,
  IndianRupee,
  Link2,
  RotateCcw,
  XCircle,
} from "lucide-react";
import { ProtectedRoute } from "@/components/ProtectedRoute";
import { DashboardShell, type NavTab } from "@/components/ui/DashboardShell";
import { StatCard } from "@/components/ui/StatCard";
import { Alert } from "@/components/ui/Alert";
import { Badge } from "@/components/ui/Badge";
import { BookCatalogPanel } from "@/components/panels/BookCatalogPanel";
import { useAuth } from "@/context/AuthContext";
import {
  booksApi,
  borrowingsApi,
  finesApi,
  getErrorMessage,
  reservationsApi,
} from "@/lib/api-client";
import { formatCurrencyInr, formatDate } from "@/lib/format";
import type {
  BookResponse,
  BorrowingResponse,
  FineResponse,
  ReservationResponse,
} from "@/types/library";

const STUDENT_TABS: NavTab[] = [
  { id: "catalog", label: "Browse Books", icon: <BookOpen className="h-4 w-4" /> },
  { id: "borrowings", label: "My Borrowings", icon: <History className="h-4 w-4" /> },
  { id: "reservations", label: "My Reservations", icon: <CalendarClock className="h-4 w-4" /> },
  { id: "fines", label: "My Fines", icon: <IndianRupee className="h-4 w-4" /> },
];

function StudentDashboardContent() {
  const { session, linkStudentId, attachStudentIdentity } = useAuth();
  const authHeader = session?.authHeader ?? "";
  const studentId = session?.userId ?? null;

  const [activeTab, setActiveTab] = useState("catalog");
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const [studentIdField, setStudentIdField] = useState("");
  const [linkingId, setLinkingId] = useState(false);

  const [books, setBooks] = useState<BookResponse[]>([]);
  const [borrowings, setBorrowings] = useState<BorrowingResponse[]>([]);
  const [reservations, setReservations] = useState<ReservationResponse[]>([]);
  const [fines, setFines] = useState<FineResponse[]>([]);
  const [cancellingId, setCancellingId] = useState<number | null>(null);
  const [requestingReturnId, setRequestingReturnId] = useState<number | null>(null);

  const fetchStudentData = useCallback(async () => {
    const booksData = await booksApi.getAll(authHeader);
    if (studentId === null) {
      return {
        booksData,
        borrowingData: null as BorrowingResponse[] | null,
        reservationData: null as ReservationResponse[] | null,
        fineData: null as FineResponse[] | null,
      };
    }

    const [borrowingData, reservationData, fineData] = await Promise.all([
      borrowingsApi.getByStudent(authHeader, studentId),
      reservationsApi.getByStudent(authHeader, studentId),
      finesApi.getByStudent(authHeader, studentId),
    ]);
    return { booksData, borrowingData, reservationData, fineData };
  }, [authHeader, studentId]);

  const applyStudentData = useCallback(
    (data: Awaited<ReturnType<typeof fetchStudentData>>) => {
      setBooks(data.booksData);
      if (data.borrowingData !== null) setBorrowings(data.borrowingData);
      if (data.reservationData !== null) setReservations(data.reservationData);
      if (data.fineData !== null) setFines(data.fineData);
    },
    []
  );

  const loadData = useCallback(async () => {
    if (!authHeader) return;
    setLoading(true);
    setError(null);
    try {
      const data = await fetchStudentData();
      applyStudentData(data);
    } catch (err) {
      setError(getErrorMessage(err, "Failed to load student library data."));
    } finally {
      setLoading(false);
    }
  }, [authHeader, fetchStudentData, applyStudentData]);

  useEffect(() => {
    if (!authHeader) return;
    let active = true;
    fetchStudentData()
      .then((data) => {
        if (!active) return;
        setError(null);
        applyStudentData(data);
      })
      .catch((err) => {
        if (!active) return;
        setError(getErrorMessage(err, "Failed to load student library data."));
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [authHeader, fetchStudentData, applyStudentData]);

  const handleLinkStudentId = async (event: React.FormEvent) => {
    event.preventDefault();
    setError(null);
    setSuccess(null);

    const parsed = Number.parseInt(studentIdField.trim(), 10);
    if (!Number.isInteger(parsed) || parsed <= 0) {
      setError("Please enter a valid positive numeric Student ID.");
      return;
    }

    setLinkingId(true);
    try {
      await linkStudentId(parsed);
      setStudentIdField("");
      setSuccess(`Verified and linked Student ID #${parsed}.`);
    } catch (err) {
      setError(getErrorMessage(err, "Unable to verify Student ID."));
    } finally {
      setLinkingId(false);
    }
  };

  const handleCancelReservation = async (reservation: ReservationResponse) => {
    setError(null);
    setSuccess(null);
    setCancellingId(reservation.id);
    try {
      await reservationsApi.cancel(authHeader, reservation.id);
      setSuccess(`Cancelled reservation #${reservation.id} for "${reservation.bookTitle}".`);
      await loadData();
    } catch (err) {
      setError(getErrorMessage(err, "Unable to cancel reservation."));
    } finally {
      setCancellingId(null);
    }
  };

  const handleRequestReturn = async (borrowing: BorrowingResponse) => {
    setError(null);
    setSuccess(null);
    setRequestingReturnId(borrowing.id);
    try {
      const updated = await borrowingsApi.requestReturn(authHeader, borrowing.id);
      const fineNote =
        updated.fineAmount > 0
          ? ` Frozen overdue fine: ${formatCurrencyInr(updated.fineAmount)} (${updated.finePaymentStatus}).`
          : "";
      setSuccess(
        `Return request submitted for "${updated.bookTitle}" on ${formatDate(updated.returnRequestDate)}.${fineNote}`
      );
      await loadData();
    } catch (err) {
      setError(getErrorMessage(err, "Unable to submit return request."));
    } finally {
      setRequestingReturnId(null);
    }
  };

  const handleReservationCreated = async (reservation: ReservationResponse) => {
    attachStudentIdentity(reservation.studentId, reservation.studentName);
    await loadData();
  };

  const unpaidFineTotal = fines
    .filter((f) => f.paymentStatus === "UNPAID")
    .reduce((sum, f) => sum + Number(f.fineAmount), 0);

  return (
    <DashboardShell
      title="Student Portal"
      subtitle="Browse the catalog, reserve books, and review your borrowing history and fines."
      tabs={STUDENT_TABS}
      activeTab={activeTab}
      onTabChange={setActiveTab}
      onRefresh={() => void loadData()}
      isRefreshing={loading}
    >
      {error && (
        <div className="mb-6">
          <Alert variant="error" message={error} onClose={() => setError(null)} />
        </div>
      )}
      {success && (
        <div className="mb-6">
          <Alert variant="success" message={success} onClose={() => setSuccess(null)} />
        </div>
      )}

      {studentId === null && (
        <form
          onSubmit={handleLinkStudentId}
          className="mb-6 rounded-2xl border border-indigo-200 bg-indigo-50/70 p-5 flex flex-col gap-3 sm:flex-row sm:items-end"
        >
          <div className="flex-1">
            <label htmlFor="link-student-id" className="block text-xs font-semibold text-indigo-950">
              Link Your Student ID to View Borrowings, Reservations & Fines
            </label>
            <p className="mt-0.5 text-xs text-indigo-800/80">
              Your Student ID is verified against your authenticated account (or auto-linked when you
              reserve a book).
            </p>
            <input
              id="link-student-id"
              type="number"
              min={1}
              required
              value={studentIdField}
              onChange={(e) => setStudentIdField(e.target.value)}
              placeholder="Enter your numeric Student ID (e.g. 2)"
              className="mt-2 w-full max-w-xs rounded-xl border border-indigo-300 bg-white px-3.5 py-2 text-sm focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
            />
          </div>
          <button
            type="submit"
            disabled={linkingId}
            className="inline-flex items-center gap-2 self-start rounded-xl bg-indigo-600 px-4 py-2 text-sm font-semibold text-white hover:bg-indigo-700 disabled:opacity-60"
          >
            <Link2 className="h-4 w-4" />
            <span>{linkingId ? "Verifying..." : "Verify & Link ID"}</span>
          </button>
        </form>
      )}

      <div className="mb-6 grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
        <StatCard
          label="Available Books"
          value={books.filter((b) => b.availableCopies > 0).length}
          subtext={`Out of ${books.length} catalog titles`}
          icon={<BookOpen className="h-5 w-5" />}
          accent="indigo"
        />
        <StatCard
          label="Active Borrowings"
          value={studentId !== null ? borrowings.filter((b) => b.status !== "RETURNED").length : "—"}
          subtext={studentId !== null ? `${borrowings.length} total records` : "Link Student ID"}
          icon={<History className="h-5 w-5" />}
          accent="emerald"
        />
        <StatCard
          label="Pending Reservations"
          value={studentId !== null ? reservations.filter((r) => r.status === "PENDING").length : "—"}
          subtext={studentId !== null ? `${reservations.length} total` : "Link Student ID"}
          icon={<CalendarClock className="h-5 w-5" />}
          accent="amber"
        />
        <StatCard
          label="Unpaid Fines"
          value={studentId !== null ? formatCurrencyInr(unpaidFineTotal) : "—"}
          subtext={studentId !== null ? `${fines.length} fine record(s)` : "Link Student ID"}
          icon={<IndianRupee className="h-5 w-5" />}
          accent="rose"
        />
      </div>

      {activeTab === "catalog" && (
        <BookCatalogPanel
          authHeader={authHeader}
          books={books}
          canManage={false}
          canReserve={true}
          onBooksChanged={loadData}
          onReservationCreated={handleReservationCreated}
        />
      )}

      {activeTab === "borrowings" && (
        <div className="overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-sm">
          <div className="overflow-x-auto">
            <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
              <thead className="bg-slate-50 text-xs font-semibold uppercase tracking-wider text-slate-500">
                <tr>
                  <th className="px-4 py-3.5">ID</th>
                  <th className="px-4 py-3.5">Book</th>
                  <th className="px-4 py-3.5">Issued</th>
                  <th className="px-4 py-3.5">Due Date</th>
                  <th className="px-4 py-3.5">Return / Request</th>
                  <th className="px-4 py-3.5">Fine</th>
                  <th className="px-4 py-3.5">Status</th>
                  <th className="px-4 py-3.5 text-right">Action</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {studentId === null ? (
                  <tr>
                    <td colSpan={8} className="px-4 py-8 text-center text-slate-500">
                      Link your Student ID above to load your personal borrowing history.
                    </td>
                  </tr>
                ) : borrowings.length === 0 ? (
                  <tr>
                    <td colSpan={8} className="px-4 py-8 text-center text-slate-500">
                      You have no borrowing records yet.
                    </td>
                  </tr>
                ) : (
                  borrowings.map((item) => (
                    <tr key={item.id} className="hover:bg-slate-50/70">
                      <td className="px-4 py-3 font-mono text-xs text-slate-500">#{item.id}</td>
                      <td className="px-4 py-3">
                        <p className="font-medium text-slate-900">{item.bookTitle}</p>
                        <p className="font-mono text-xs text-slate-500">{item.bookIsbn}</p>
                      </td>
                      <td className="px-4 py-3 text-xs text-slate-600">{formatDate(item.issueDate)}</td>
                      <td className="px-4 py-3 text-xs text-slate-600">{formatDate(item.dueDate)}</td>
                      <td className="px-4 py-3 text-xs text-slate-600">
                        {item.returnDate ? (
                          <span>Ret: {formatDate(item.returnDate)}</span>
                        ) : item.returnRequestDate ? (
                          <span className="font-medium text-indigo-700">
                            Req: {formatDate(item.returnRequestDate)}
                          </span>
                        ) : (
                          <span>—</span>
                        )}
                      </td>
                      <td className="px-4 py-3 text-xs">
                        {item.fineAmount > 0 ? (
                          <div className="space-y-1">
                            <p className="font-semibold text-slate-900">
                              {formatCurrencyInr(item.fineAmount)}
                            </p>
                            <Badge
                              variant={
                                item.finePaymentStatus === "PAID"
                                  ? "success"
                                  : item.finePaymentStatus === "UNPAID"
                                    ? "danger"
                                    : "neutral"
                              }
                            >
                              {item.finePaymentStatus}
                            </Badge>
                          </div>
                        ) : (
                          <span className="text-slate-400">₹0.00</span>
                        )}
                      </td>
                      <td className="px-4 py-3">
                        <Badge
                          variant={
                            item.status === "RETURNED"
                              ? "success"
                              : item.status === "RETURN_REQUESTED"
                                ? "info"
                                : item.status === "OVERDUE"
                                  ? "danger"
                                  : "warning"
                          }
                        >
                          {item.status}
                        </Badge>
                      </td>
                      <td className="px-4 py-3 text-right">
                        {item.status === "ISSUED" || item.status === "OVERDUE" ? (
                          <button
                            type="button"
                            disabled={requestingReturnId === item.id}
                            onClick={() => handleRequestReturn(item)}
                            className="inline-flex items-center gap-1 rounded-lg bg-indigo-600 px-3 py-1.5 text-xs font-semibold text-white hover:bg-indigo-700 disabled:opacity-60"
                          >
                            <RotateCcw className="h-3.5 w-3.5" />
                            <span>
                              {requestingReturnId === item.id ? "Submitting..." : "Request Return"}
                            </span>
                          </button>
                        ) : item.status === "RETURN_REQUESTED" ? (
                          <span className="text-xs font-medium text-indigo-700">
                            {item.finePaymentStatus === "UNPAID"
                              ? "Pay fine for approval"
                              : "Awaiting Admin Approval"}
                          </span>
                        ) : (
                          <span className="text-xs text-slate-400">Completed</span>
                        )}
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {activeTab === "reservations" && (
        <div className="overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-sm">
          <div className="overflow-x-auto">
            <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
              <thead className="bg-slate-50 text-xs font-semibold uppercase tracking-wider text-slate-500">
                <tr>
                  <th className="px-4 py-3.5">ID</th>
                  <th className="px-4 py-3.5">Book</th>
                  <th className="px-4 py-3.5">Reserved</th>
                  <th className="px-4 py-3.5">Expires</th>
                  <th className="px-4 py-3.5">Status</th>
                  <th className="px-4 py-3.5 text-right">Action</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {studentId === null ? (
                  <tr>
                    <td colSpan={6} className="px-4 py-8 text-center text-slate-500">
                      Link your Student ID above (or reserve a book) to view your reservations.
                    </td>
                  </tr>
                ) : reservations.length === 0 ? (
                  <tr>
                    <td colSpan={6} className="px-4 py-8 text-center text-slate-500">
                      You have no reservations yet.
                    </td>
                  </tr>
                ) : (
                  reservations.map((item) => (
                    <tr key={item.id} className="hover:bg-slate-50/70">
                      <td className="px-4 py-3 font-mono text-xs text-slate-500">#{item.id}</td>
                      <td className="px-4 py-3">
                        <p className="font-medium text-slate-900">{item.bookTitle}</p>
                        <p className="font-mono text-xs text-slate-500">{item.bookIsbn}</p>
                      </td>
                      <td className="px-4 py-3 text-xs text-slate-600">
                        {formatDate(item.reservationDate)}
                      </td>
                      <td className="px-4 py-3 text-xs text-slate-600">
                        {formatDate(item.expiryDate)}
                      </td>
                      <td className="px-4 py-3">
                        <Badge
                          variant={
                            item.status === "FULFILLED"
                              ? "success"
                              : item.status === "PENDING"
                                ? "warning"
                                : item.status === "EXPIRED"
                                  ? "danger"
                                  : "neutral"
                          }
                        >
                          {item.status}
                        </Badge>
                      </td>
                      <td className="px-4 py-3 text-right">
                        {item.status === "PENDING" ? (
                          <button
                            type="button"
                            disabled={cancellingId === item.id}
                            onClick={() => handleCancelReservation(item)}
                            className="inline-flex items-center gap-1 rounded-lg border border-rose-200 px-2.5 py-1.5 text-xs font-medium text-rose-700 hover:bg-rose-50 disabled:opacity-60"
                          >
                            <XCircle className="h-3.5 w-3.5" />
                            <span>{cancellingId === item.id ? "Cancelling..." : "Cancel"}</span>
                          </button>
                        ) : (
                          <span className="text-xs text-slate-400">—</span>
                        )}
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {activeTab === "fines" && (
        <div className="overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-sm">
          <div className="overflow-x-auto">
            <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
              <thead className="bg-slate-50 text-xs font-semibold uppercase tracking-wider text-slate-500">
                <tr>
                  <th className="px-4 py-3.5">Borrowing</th>
                  <th className="px-4 py-3.5">Book</th>
                  <th className="px-4 py-3.5">Due / Returned</th>
                  <th className="px-4 py-3.5">Overdue Days</th>
                  <th className="px-4 py-3.5">Fine Amount</th>
                  <th className="px-4 py-3.5">Payment Status</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {studentId === null ? (
                  <tr>
                    <td colSpan={6} className="px-4 py-8 text-center text-slate-500">
                      Link your Student ID above to view your fine records.
                    </td>
                  </tr>
                ) : fines.length === 0 ? (
                  <tr>
                    <td colSpan={6} className="px-4 py-8 text-center text-slate-500">
                      You have no overdue fines.
                    </td>
                  </tr>
                ) : (
                  fines.map((fine) => (
                    <tr key={fine.borrowingId} className="hover:bg-slate-50/70">
                      <td className="px-4 py-3 font-mono text-xs text-slate-500">
                        #{fine.borrowingId}
                      </td>
                      <td className="px-4 py-3">
                        <p className="font-medium text-slate-900">{fine.bookTitle}</p>
                        <p className="font-mono text-xs text-slate-500">{fine.bookIsbn}</p>
                      </td>
                      <td className="px-4 py-3 text-xs text-slate-600">
                        <p>Due: {formatDate(fine.dueDate)}</p>
                        {fine.returnDate ? (
                          <p>Ret: {formatDate(fine.returnDate)}</p>
                        ) : fine.returnRequestDate ? (
                          <p className="font-medium text-indigo-700">
                            Req: {formatDate(fine.returnRequestDate)}
                          </p>
                        ) : (
                          <p>Ret: —</p>
                        )}
                      </td>
                      <td className="px-4 py-3 font-semibold text-slate-700">{fine.overdueDays}</td>
                      <td className="px-4 py-3 font-semibold text-slate-900">
                        {formatCurrencyInr(fine.fineAmount)}
                      </td>
                      <td className="px-4 py-3">
                        <Badge
                          variant={
                            fine.paymentStatus === "PAID"
                              ? "success"
                              : fine.paymentStatus === "UNPAID"
                                ? "danger"
                                : "neutral"
                          }
                        >
                          {fine.paymentStatus}
                        </Badge>
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </DashboardShell>
  );
}

export default function StudentPage() {
  return (
    <ProtectedRoute allowedRoles={["STUDENT"]}>
      <StudentDashboardContent />
    </ProtectedRoute>
  );
}
