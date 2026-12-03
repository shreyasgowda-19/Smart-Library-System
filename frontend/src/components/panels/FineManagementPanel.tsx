"use client";

import React, { useState } from "react";
import { CheckCircle2, IndianRupee } from "lucide-react";
import { finesApi, getErrorMessage } from "@/lib/api-client";
import { formatCurrencyInr, formatDate } from "@/lib/format";
import type { FineResponse, FineSummaryResponse } from "@/types/library";
import { Alert } from "@/components/ui/Alert";
import { Badge } from "@/components/ui/Badge";
import { StatCard } from "@/components/ui/StatCard";

interface FineManagementPanelProps {
  authHeader: string;
  fines: FineResponse[];
  summary?: FineSummaryResponse | null;
  onDataChanged: () => Promise<void>;
}

export function FineManagementPanel({
  authHeader,
  fines,
  summary,
  onDataChanged,
}: FineManagementPanelProps) {
  const [payingId, setPayingId] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const handleMarkPaid = async (fine: FineResponse) => {
    setError(null);
    setSuccess(null);
    setPayingId(fine.borrowingId);
    try {
      const updated = await finesApi.markPaid(authHeader, fine.borrowingId);
      setSuccess(
        `Marked fine of ${formatCurrencyInr(updated.fineAmount)} for Borrowing #${updated.borrowingId} as PAID.`
      );
      await onDataChanged();
    } catch (err) {
      setError(getErrorMessage(err, "Unable to settle fine."));
    } finally {
      setPayingId(null);
    }
  };

  return (
    <div className="space-y-6">
      {error && <Alert variant="error" message={error} onClose={() => setError(null)} />}
      {success && <Alert variant="success" message={success} onClose={() => setSuccess(null)} />}

      {summary && (
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
          <StatCard
            label="Daily Fine Rate"
            value={formatCurrencyInr(summary.dailyFineRate)}
            subtext="Per overdue day"
            icon={<IndianRupee className="h-5 w-5" />}
            accent="indigo"
          />
          <StatCard
            label="Total Fines"
            value={formatCurrencyInr(summary.totalFineAmount)}
            subtext={`${summary.totalFineRecords} fine record(s)`}
            icon={<IndianRupee className="h-5 w-5" />}
            accent="slate"
          />
          <StatCard
            label="Unpaid Fines"
            value={formatCurrencyInr(summary.totalUnpaidAmount)}
            subtext={`${summary.unpaidCount} unpaid`}
            icon={<IndianRupee className="h-5 w-5" />}
            accent="rose"
          />
          <StatCard
            label="Collected Fines"
            value={formatCurrencyInr(summary.totalPaidAmount)}
            subtext={`${summary.paidCount} paid`}
            icon={<CheckCircle2 className="h-5 w-5" />}
            accent="emerald"
          />
        </div>
      )}

      <div className="overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-sm">
        <div className="overflow-x-auto">
          <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
            <thead className="bg-slate-50 text-xs font-semibold uppercase tracking-wider text-slate-500">
              <tr>
                <th className="px-4 py-3.5">Borrowing</th>
                <th className="px-4 py-3.5">Student</th>
                <th className="px-4 py-3.5">Book</th>
                <th className="px-4 py-3.5">Due / Returned</th>
                <th className="px-4 py-3.5">Overdue Days</th>
                <th className="px-4 py-3.5">Fine</th>
                <th className="px-4 py-3.5">Status</th>
                <th className="px-4 py-3.5 text-right">Action</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {fines.length === 0 ? (
                <tr>
                  <td colSpan={8} className="px-4 py-8 text-center text-slate-500">
                    No overdue fine records found.
                  </td>
                </tr>
              ) : (
                fines.map((fine) => (
                  <tr key={fine.borrowingId} className="hover:bg-slate-50/70">
                    <td className="px-4 py-3 font-mono text-xs text-slate-500">
                      #{fine.borrowingId}
                    </td>
                    <td className="px-4 py-3">
                      <p className="font-medium text-slate-900">{fine.studentName}</p>
                      <p className="text-xs text-slate-500">{fine.studentEmail}</p>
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
                        <p className="text-amber-700">Active (Walk-in)</p>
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
                    <td className="px-4 py-3 text-right">
                      {fine.paymentStatus === "UNPAID" ? (
                        <button
                          type="button"
                          disabled={payingId === fine.borrowingId}
                          onClick={() => handleMarkPaid(fine)}
                          className="rounded-lg bg-emerald-600 px-3 py-1.5 text-xs font-semibold text-white hover:bg-emerald-700 disabled:opacity-60"
                        >
                          {payingId === fine.borrowingId ? "Saving..." : "Mark Paid"}
                        </button>
                      ) : (
                        <span className="text-xs text-slate-400">Settled</span>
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
