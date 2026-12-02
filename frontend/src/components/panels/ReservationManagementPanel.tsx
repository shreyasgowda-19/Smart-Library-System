"use client";

import React, { useState } from "react";
import { Check, XCircle } from "lucide-react";
import { getErrorMessage, reservationsApi } from "@/lib/api-client";
import { formatDate } from "@/lib/format";
import type { ReservationResponse } from "@/types/library";
import { Alert } from "@/components/ui/Alert";
import { Badge } from "@/components/ui/Badge";

interface ReservationManagementPanelProps {
  authHeader: string;
  reservations: ReservationResponse[];
  pendingReservations: ReservationResponse[];
  onDataChanged: () => Promise<void>;
}

export function ReservationManagementPanel({
  authHeader,
  reservations,
  pendingReservations,
  onDataChanged,
}: ReservationManagementPanelProps) {
  const [filter, setFilter] = useState<"PENDING" | "ALL">("PENDING");
  const [busyId, setBusyId] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const activeList = filter === "PENDING" ? pendingReservations : reservations;

  const handleFulfill = async (reservation: ReservationResponse) => {
    setError(null);
    setSuccess(null);
    setBusyId(reservation.id);
    try {
      const res = await reservationsApi.fulfill(authHeader, reservation.id);
      setSuccess(
        `Fulfilled reservation #${res.reservation.id} and issued "${res.borrowing.bookTitle}" (Borrowing #${res.borrowing.id}).`
      );
      await onDataChanged();
    } catch (err) {
      setError(getErrorMessage(err, "Unable to fulfill reservation."));
    } finally {
      setBusyId(null);
    }
  };

  const handleCancel = async (reservation: ReservationResponse) => {
    setError(null);
    setSuccess(null);
    setBusyId(reservation.id);
    try {
      const updated = await reservationsApi.cancel(authHeader, reservation.id);
      setSuccess(`Cancelled reservation #${updated.id}.`);
      await onDataChanged();
    } catch (err) {
      setError(getErrorMessage(err, "Unable to cancel reservation."));
    } finally {
      setBusyId(null);
    }
  };

  return (
    <div className="space-y-5">
      {error && <Alert variant="error" message={error} onClose={() => setError(null)} />}
      {success && <Alert variant="success" message={success} onClose={() => setSuccess(null)} />}

      <div className="flex items-center gap-2">
        <button
          type="button"
          onClick={() => setFilter("PENDING")}
          className={`rounded-xl px-3.5 py-1.5 text-xs font-semibold transition ${
            filter === "PENDING"
              ? "bg-indigo-600 text-white"
              : "border border-slate-200 bg-white text-slate-600 hover:bg-slate-50"
          }`}
        >
          Pending ({pendingReservations.length})
        </button>
        <button
          type="button"
          onClick={() => setFilter("ALL")}
          className={`rounded-xl px-3.5 py-1.5 text-xs font-semibold transition ${
            filter === "ALL"
              ? "bg-indigo-600 text-white"
              : "border border-slate-200 bg-white text-slate-600 hover:bg-slate-50"
          }`}
        >
          All Reservations ({reservations.length})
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
                <th className="px-4 py-3.5">Reserved</th>
                <th className="px-4 py-3.5">Expires</th>
                <th className="px-4 py-3.5">Status</th>
                <th className="px-4 py-3.5 text-right">Actions</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {activeList.length === 0 ? (
                <tr>
                  <td colSpan={7} className="px-4 py-8 text-center text-slate-500">
                    No reservations found.
                  </td>
                </tr>
              ) : (
                activeList.map((item) => (
                  <tr key={item.id} className="hover:bg-slate-50/70">
                    <td className="px-4 py-3 font-mono text-xs text-slate-500">#{item.id}</td>
                    <td className="px-4 py-3">
                      <p className="font-medium text-slate-900">{item.bookTitle}</p>
                      <p className="font-mono text-xs text-slate-500">{item.bookIsbn}</p>
                    </td>
                    <td className="px-4 py-3">
                      <p className="font-medium text-slate-900">{item.studentName}</p>
                      <p className="text-xs text-slate-500">{item.studentEmail}</p>
                    </td>
                    <td className="px-4 py-3 text-xs text-slate-600">
                      {formatDate(item.reservationDate)}
                    </td>
                    <td className="px-4 py-3 text-xs text-slate-600">{formatDate(item.expiryDate)}</td>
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
                        <div className="inline-flex items-center gap-2">
                          <button
                            type="button"
                            disabled={busyId === item.id}
                            onClick={() => handleFulfill(item)}
                            className="inline-flex items-center gap-1 rounded-lg bg-indigo-600 px-2.5 py-1.5 text-xs font-semibold text-white hover:bg-indigo-700 disabled:opacity-60"
                          >
                            <Check className="h-3.5 w-3.5" />
                            <span>Fulfill</span>
                          </button>
                          <button
                            type="button"
                            disabled={busyId === item.id}
                            onClick={() => handleCancel(item)}
                            className="inline-flex items-center gap-1 rounded-lg border border-rose-200 px-2.5 py-1.5 text-xs font-medium text-rose-700 hover:bg-rose-50 disabled:opacity-60"
                          >
                            <XCircle className="h-3.5 w-3.5" />
                            <span>Cancel</span>
                          </button>
                        </div>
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
    </div>
  );
}
