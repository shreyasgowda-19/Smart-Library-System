"use client";

import React, { useState } from "react";
import { ArrowRightLeft, CheckCircle2, IndianRupee, RotateCcw } from "lucide-react";
import { borrowingsApi, finesApi, getErrorMessage } from "@/lib/api-client";
import { formatCurrencyInr, formatDate } from "@/lib/format";
import type { BookResponse, BorrowingResponse, UserResponse } from "@/types/library";
import { Alert } from "@/components/ui/Alert";
import { Badge } from "@/components/ui/Badge";

interface BorrowingManagementPanelProps {
  authHeader: string;
  borrowings: BorrowingResponse[];
  overdueBorrowings: BorrowingResponse[];
  books: BookResponse[];
  students: UserResponse[];
  canApproveReturns?: boolean;
  onDataChanged: () => Promise<void>;
}

export function BorrowingManagementPanel({
  authHeader,
  borrowings,
  overdueBorrowings,
  books,
  students,
  canApproveReturns = false,
  onDataChanged,
}: BorrowingManagementPanelProps) {
  const [filter, setFilter] = useState<"ALL" | "RETURN_REQUESTED" | "OVERDUE">("ALL");
  const [bookId, setBookId] = useState("");
  const [studentId, setStudentId] = useState("");
  const [dueDate, setDueDate] = useState("");

  const [submitting, setSubmitting] = useState(false);
  const [returningId, setReturningId] = useState<number | null>(null);
  const [approvingId, setApprovingId] = useState<number | null>(null);
  const [payingId, setPayingId] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const availableBooks = books.filter((b) => b.availableCopies > 0);
  const returnRequestRows = borrowings.filter((b) => b.status === "RETURN_REQUESTED");
  const activeRows =
    filter === "ALL"
      ? borrowings
      : filter === "RETURN_REQUESTED"
        ? returnRequestRows
        : overdueBorrowings;

  const handleIssue = async (event: React.FormEvent) => {
    event.preventDefault();
    setError(null);
    setSuccess(null);

    const parsedBookId = Number.parseInt(bookId, 10);
    const parsedStudentId = Number.parseInt(studentId, 10);
    if (!Number.isInteger(parsedBookId) || !Number.isInteger(parsedStudentId)) {
      setError("Please select both a book and a student.");
      return;
    }

    setSubmitting(true);
    try {
      const created = await borrowingsApi.issue(authHeader, {
        bookId: parsedBookId,
        studentId: parsedStudentId,
        dueDate: dueDate || undefined,
      });
      setBookId("");
      setStudentId("");
      setDueDate("");
      setSuccess(
        `Issued "${created.bookTitle}" to ${created.studentName} (Due ${formatDate(created.dueDate)}).`
      );
      await onDataChanged();
    } catch (err) {
      setError(getErrorMessage(err, "Unable to issue book."));
    } finally {
      setSubmitting(false);
    }
  };

  const handleReturn = async (borrowing: BorrowingResponse) => {
    setError(null);
    setSuccess(null);
    setReturningId(borrowing.id);
    try {
      const updated = await borrowingsApi.returnBook(authHeader, borrowing.id);
      setSuccess(`Marked "${updated.bookTitle}" as returned.`);
      await onDataChanged();
    } catch (err) {
      setError(getErrorMessage(err, "Unable to return book."));
    } finally {
      setReturningId(null);
    }
  };

  const handleApproveReturn = async (borrowing: BorrowingResponse) => {
    setError(null);
    setSuccess(null);
    setApprovingId(borrowing.id);
    try {
      const updated = await borrowingsApi.approveReturn(authHeader, borrowing.id);
      setSuccess(
        `Approved return for "${updated.bookTitle}" (Returned ${formatDate(updated.returnDate)}).`
      );
      await onDataChanged();
    } catch (err) {
      setError(getErrorMessage(err, "Unable to approve return request."));
    } finally {
      setApprovingId(null);
    }
  };

  const handleMarkFinePaid = async (borrowing: BorrowingResponse) => {
    setError(null);
    setSuccess(null);
    setPayingId(borrowing.id);
    try {
      const updated = await finesApi.markPaid(authHeader, borrowing.id);
      setSuccess(
        `Verified fine payment of ${formatCurrencyInr(updated.fineAmount)} for Borrowing #${updated.borrowingId}.`
      );
      await onDataChanged();
    } catch (err) {
      setError(getErrorMessage(err, "Unable to mark fine as paid."));
    } finally {
      setPayingId(null);
    }
  };

  return (
    <div className="space-y-6">
      {error && <Alert variant="error" message={error} onClose={() => setError(null)} />}
      {success && <Alert variant="success" message={success} onClose={() => setSuccess(null)} />}

      <form
        onSubmit={handleIssue}
        className="rounded-2xl border border-slate-200 bg-white p-6 shadow-sm space-y-4"
      >
        <div className="flex items-center gap-2">
          <ArrowRightLeft className="h-4 w-4 text-indigo-600" />
          <h3 className="text-base font-semibold text-slate-900">Issue Book to Student</h3>
        </div>
        <div className="grid grid-cols-1 gap-4 md:grid-cols-4">
          <div>
            <label htmlFor="issue-book" className="block text-xs font-semibold text-slate-700">
              Available Book *
            </label>
            <select
              id="issue-book"
              required
              value={bookId}
              onChange={(e) => setBookId(e.target.value)}
              className="mt-1.5 w-full rounded-xl border border-slate-300 bg-white px-3 py-2 text-sm focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
            >
              <option value="">Select a book...</option>
              {availableBooks.map((book) => (
                <option key={book.id} value={book.id}>
                  #{book.id} — {book.title} ({book.availableCopies} left)
                </option>
              ))}
            </select>
          </div>

          <div>
            <label htmlFor="issue-student" className="block text-xs font-semibold text-slate-700">
              Student *
            </label>
            <select
              id="issue-student"
              required
              value={studentId}
              onChange={(e) => setStudentId(e.target.value)}
              className="mt-1.5 w-full rounded-xl border border-slate-300 bg-white px-3 py-2 text-sm focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
            >
              <option value="">Select a student...</option>
              {students.map((student) => (
                <option key={student.id} value={student.id}>
                  #{student.id} — {student.fullName} ({student.email})
                </option>
              ))}
            </select>
          </div>

          <div>
            <label htmlFor="issue-due" className="block text-xs font-semibold text-slate-700">
              Due Date (default 14 days)
            </label>
            <input
              id="issue-due"
              type="date"
              value={dueDate}
              onChange={(e) => setDueDate(e.target.value)}
              className="mt-1.5 w-full rounded-xl border border-slate-300 px-3 py-2 text-sm focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
            />
          </div>

          <div className="flex items-end">
            <button
              type="submit"
              disabled={submitting}
              className="w-full rounded-xl bg-indigo-600 px-4 py-2 text-sm font-semibold text-white hover:bg-indigo-700 disabled:opacity-60"
            >
              {submitting ? "Issuing..." : "Issue Book"}
            </button>
          </div>
        </div>
      </form>

      <div className="flex items-center gap-2">
        <button
          type="button"
          onClick={() => setFilter("ALL")}
          className={`rounded-xl px-3.5 py-1.5 text-xs font-semibold transition ${
            filter === "ALL"
              ? "bg-indigo-600 text-white"
              : "border border-slate-200 bg-white text-slate-600 hover:bg-slate-50"
          }`}
        >
          All Borrowings ({borrowings.length})
        </button>
        <button
          type="button"
          onClick={() => setFilter("RETURN_REQUESTED")}
          className={`rounded-xl px-3.5 py-1.5 text-xs font-semibold transition ${
            filter === "RETURN_REQUESTED"
              ? "bg-indigo-600 text-white"
              : "border border-slate-200 bg-white text-slate-600 hover:bg-slate-50"
          }`}
        >
          Return Requests ({returnRequestRows.length})
        </button>
        <button
          type="button"
          onClick={() => setFilter("OVERDUE")}
          className={`rounded-xl px-3.5 py-1.5 text-xs font-semibold transition ${
            filter === "OVERDUE"
              ? "bg-rose-600 text-white"
              : "border border-slate-200 bg-white text-slate-600 hover:bg-slate-50"
          }`}
        >
          Overdue ({overdueBorrowings.length})
        </button>
      </div>

      <div className="overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-sm">
        <div className="overflow-x-auto">
          <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
            <thead className="bg-slate-50 text-xs font-semibold uppercase tracking-wider text-slate-500">
              <tr>
                <th className="px-4 py-3.5">ID</th>
                <th className="px-4 py-3.5">Book</th>
                <th className="px-4 py-3.5">Student</th>
                <th className="px-4 py-3.5">Dates</th>
                <th className="px-4 py-3.5">Fine & Payment</th>
                <th className="px-4 py-3.5">Status</th>
                <th className="px-4 py-3.5 text-right">Action</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {activeRows.length === 0 ? (
                <tr>
                  <td colSpan={7} className="px-4 py-8 text-center text-slate-500">
                    No borrowing records found.
                  </td>
                </tr>
              ) : (
                activeRows.map((row) => {
                  const hasUnpaidFine =
                    row.finePaymentStatus === "UNPAID" ||
                    (row.fineAmount > 0 && row.finePaymentStatus !== "PAID");

                  return (
                    <tr key={row.id} className="hover:bg-slate-50/70">
                      <td className="px-4 py-3 font-mono text-xs text-slate-500">#{row.id}</td>
                      <td className="px-4 py-3">
                        <p className="font-medium text-slate-900">{row.bookTitle}</p>
                        <p className="font-mono text-xs text-slate-500">{row.bookIsbn}</p>
                      </td>
                      <td className="px-4 py-3">
                        <p className="font-medium text-slate-900">{row.studentName}</p>
                        <p className="text-xs text-slate-500">{row.studentEmail}</p>
                      </td>
                      <td className="px-4 py-3 text-xs text-slate-600 space-y-0.5">
                        <p>Issued: {formatDate(row.issueDate)}</p>
                        <p>Due: {formatDate(row.dueDate)}</p>
                        {row.returnRequestDate && (
                          <p className="font-medium text-indigo-700">
                            Req: {formatDate(row.returnRequestDate)}
                          </p>
                        )}
                        {row.returnDate && <p>Ret: {formatDate(row.returnDate)}</p>}
                      </td>
                      <td className="px-4 py-3 text-xs">
                        {row.fineAmount > 0 || row.overdueDays > 0 ? (
                          <div className="space-y-1">
                            <p className="font-semibold text-slate-900">
                              {formatCurrencyInr(row.fineAmount)}{" "}
                              <span className="font-normal text-slate-500">
                                ({row.overdueDays}d overdue)
                              </span>
                            </p>
                            <Badge
                              variant={
                                row.finePaymentStatus === "PAID"
                                  ? "success"
                                  : row.finePaymentStatus === "UNPAID"
                                    ? "danger"
                                    : "neutral"
                              }
                            >
                              {row.finePaymentStatus}
                            </Badge>
                          </div>
                        ) : (
                          <span className="text-slate-400">No fine</span>
                        )}
                      </td>
                      <td className="px-4 py-3">
                        <Badge
                          variant={
                            row.status === "RETURNED"
                              ? "success"
                              : row.status === "RETURN_REQUESTED"
                                ? "info"
                                : row.status === "OVERDUE"
                                  ? "danger"
                                  : "warning"
                          }
                        >
                          {row.status}
                        </Badge>
                      </td>
                      <td className="px-4 py-3 text-right">
                        {row.status === "RETURNED" ? (
                          <div className="text-xs text-slate-400">
                            <p>Completed</p>
                            {row.returnApprovedByName && (
                              <p className="text-[11px]">By {row.returnApprovedByName}</p>
                            )}
                          </div>
                        ) : row.status === "RETURN_REQUESTED" ? (
                          <div className="inline-flex flex-wrap items-center justify-end gap-2">
                            {hasUnpaidFine && (
                              <button
                                type="button"
                                disabled={payingId === row.id}
                                onClick={() => handleMarkFinePaid(row)}
                                className="inline-flex items-center gap-1 rounded-lg bg-amber-600 px-2.5 py-1.5 text-xs font-semibold text-white hover:bg-amber-700 disabled:opacity-60"
                              >
                                <IndianRupee className="h-3.5 w-3.5" />
                                <span>{payingId === row.id ? "Saving..." : "Mark Fine Paid"}</span>
                              </button>
                            )}
                            {canApproveReturns ? (
                              <button
                                type="button"
                                disabled={approvingId === row.id || hasUnpaidFine}
                                title={
                                  hasUnpaidFine
                                    ? "Verify fine payment and mark as PAID before approving return"
                                    : "Approve return request and finalize book return"
                                }
                                onClick={() => handleApproveReturn(row)}
                                className="inline-flex items-center gap-1.5 rounded-lg bg-indigo-600 px-3 py-1.5 text-xs font-semibold text-white hover:bg-indigo-700 disabled:cursor-not-allowed disabled:opacity-50"
                              >
                                <CheckCircle2 className="h-3.5 w-3.5" />
                                <span>
                                  {approvingId === row.id
                                    ? "Approving..."
                                    : hasUnpaidFine
                                      ? "Pay Fine First"
                                      : "Approve Return"}
                                </span>
                              </button>
                            ) : (
                              <span className="text-xs font-medium text-indigo-700">
                                Admin Approval Required
                              </span>
                            )}
                          </div>
                        ) : (
                          <div className="inline-flex flex-wrap items-center justify-end gap-2">
                            {hasUnpaidFine && (
                              <button
                                type="button"
                                disabled={payingId === row.id}
                                onClick={() => handleMarkFinePaid(row)}
                                className="inline-flex items-center gap-1 rounded-lg bg-amber-600 px-2.5 py-1.5 text-xs font-semibold text-white hover:bg-amber-700 disabled:opacity-60"
                              >
                                <IndianRupee className="h-3.5 w-3.5" />
                                <span>{payingId === row.id ? "Saving..." : "Mark Fine Paid"}</span>
                              </button>
                            )}
                            <button
                              type="button"
                              disabled={returningId === row.id || hasUnpaidFine}
                              title={
                                hasUnpaidFine
                                  ? "Verify fine payment and mark as PAID before finalizing walk-in return"
                                  : "Process walk-in book return"
                              }
                              onClick={() => handleReturn(row)}
                              className="inline-flex items-center gap-1.5 rounded-lg bg-emerald-600 px-3 py-1.5 text-xs font-semibold text-white hover:bg-emerald-700 disabled:cursor-not-allowed disabled:opacity-50"
                            >
                              <RotateCcw className="h-3.5 w-3.5" />
                              <span>
                                {returningId === row.id
                                  ? "Returning..."
                                  : hasUnpaidFine
                                    ? "Pay Fine First"
                                    : "Return"}
                              </span>
                            </button>
                          </div>
                        )}
                      </td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
