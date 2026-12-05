"use client";

import React, { useEffect, useRef, useState } from "react";
import {
  AlertCircle,
  CheckCircle2,
  Clock,
  CreditCard,
  IndianRupee,
  RefreshCw,
  ShieldCheck,
} from "lucide-react";
import { Alert } from "@/components/ui/Alert";
import { Badge } from "@/components/ui/Badge";
import { getErrorMessage, paymentsApi } from "@/lib/api-client";
import { formatCurrencyInr, formatDate, formatDateTime } from "@/lib/format";
import {
  isTestModeRazorpayKey,
  loadRazorpayCheckoutScript,
  type RazorpayFailurePayload,
  type RazorpaySuccessPayload,
} from "@/lib/razorpay-checkout";
import type {
  FineResponse,
  PaymentTransactionResponse,
  PaymentTransactionStatus,
  RazorpayOrderResponse,
} from "@/types/library";

type CheckoutStage =
  | "idle"
  | "creating_order"
  | "loading_sdk"
  | "checkout_open"
  | "verifying"
  | "succeeded"
  | "failed"
  | "cancelled"
  | "verification_pending";

interface SessionPaymentAttempt {
  key: string;
  borrowingId: number;
  bookTitle: string;
  razorpayOrderId: string | null;
  razorpayPaymentId: string | null;
  amountInr: number;
  paymentMethod: string | null;
  status: PaymentTransactionStatus;
  detail: string | null;
  timestamp: string;
}

interface PaymentBannerState {
  stage: CheckoutStage;
  borrowingId: number;
  bookTitle: string;
  amountInr: number;
  razorpayOrderId?: string | null;
  razorpayPaymentId?: string | null;
  paymentMethod?: string | null;
  verifiedAt?: string | null;
  message: string;
}

interface StudentFinesPanelProps {
  authHeader: string;
  studentId: number | null;
  fines: FineResponse[];
  onDataChanged: () => Promise<void>;
  onGoToBorrowings?: () => void;
}

export function StudentFinesPanel({
  authHeader,
  studentId,
  fines,
  onDataChanged,
  onGoToBorrowings,
}: StudentFinesPanelProps) {
  const [banner, setBanner] = useState<PaymentBannerState | null>(null);
  const [activeBorrowingId, setActiveBorrowingId] = useState<number | null>(null);
  const [activeStage, setActiveStage] = useState<CheckoutStage>("idle");
  const [sessionAttempts, setSessionAttempts] = useState<SessionPaymentAttempt[]>([]);

  const inFlightRef = useRef(false);
  const mountedRef = useRef(true);

  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
    };
  }, []);

  const isBusy =
    activeStage === "creating_order" ||
    activeStage === "loading_sdk" ||
    activeStage === "checkout_open" ||
    activeStage === "verifying";

  const unpaidFines = fines.filter((fine) => fine.paymentStatus === "UNPAID" && fine.fineAmount > 0);
  const eligibleOnlineCount = unpaidFines.filter(
    (fine) => fine.borrowingStatus === "RETURN_REQUESTED" || fine.borrowingStatus === "RETURNED"
  ).length;
  const totalUnpaidAmount = unpaidFines.reduce((sum, fine) => sum + Number(fine.fineAmount), 0);

  const upsertSessionAttempt = (entry: SessionPaymentAttempt) => {
    if (!mountedRef.current) return;
    setSessionAttempts((prev) => {
      const idx = prev.findIndex((item) => item.key === entry.key);
      if (idx === -1) {
        return [entry, ...prev];
      }
      const next = [...prev];
      next[idx] = entry;
      return next;
    });
  };

  const latestAttemptForBorrowing = (borrowingId: number): SessionPaymentAttempt | undefined =>
    sessionAttempts.find((item) => item.borrowingId === borrowingId);

  const releaseLock = () => {
    inFlightRef.current = false;
    if (mountedRef.current) {
      setActiveBorrowingId(null);
      setActiveStage("idle");
    }
  };

  const handlePayOnline = async (fine: FineResponse) => {
    if (!authHeader || studentId === null || inFlightRef.current) {
      return;
    }

    if (fine.paymentStatus !== "UNPAID" || fine.fineAmount <= 0) {
      return;
    }

    if (fine.borrowingStatus !== "RETURN_REQUESTED" && fine.borrowingStatus !== "RETURNED") {
      setBanner({
        stage: "failed",
        borrowingId: fine.borrowingId,
        bookTitle: fine.bookTitle,
        amountInr: fine.fineAmount,
        message:
          "Please submit a return request for this book first (My Borrowings -> Request Return) before paying the fine online.",
      });
      return;
    }

    inFlightRef.current = true;
    setActiveBorrowingId(fine.borrowingId);
    setActiveStage("creating_order");
    setBanner({
      stage: "creating_order",
      borrowingId: fine.borrowingId,
      bookTitle: fine.bookTitle,
      amountInr: fine.fineAmount,
      message: `Creating secure Razorpay order for "${fine.bookTitle}"...`,
    });

    let order: RazorpayOrderResponse;
    try {
      order = await paymentsApi.createRazorpayOrder(authHeader, {
        borrowingId: fine.borrowingId,
      });
    } catch (err) {
      if (mountedRef.current) {
        setBanner({
          stage: "failed",
          borrowingId: fine.borrowingId,
          bookTitle: fine.bookTitle,
          amountInr: fine.fineAmount,
          message: getErrorMessage(err, "Unable to initiate online payment order."),
        });
      }
      releaseLock();
      return;
    }

    if (!mountedRef.current) {
      inFlightRef.current = false;
      return;
    }

    if (!isTestModeRazorpayKey(order.keyId)) {
      setBanner({
        stage: "failed",
        borrowingId: order.borrowingId,
        bookTitle: order.bookTitle,
        amountInr: order.amountInr,
        razorpayOrderId: order.razorpayOrderId,
        message: "Payment blocked: backend returned a non-Test Mode Razorpay key.",
      });
      releaseLock();
      return;
    }

    const attemptKey = order.razorpayOrderId;
    upsertSessionAttempt({
      key: attemptKey,
      borrowingId: order.borrowingId,
      bookTitle: order.bookTitle,
      razorpayOrderId: order.razorpayOrderId,
      razorpayPaymentId: null,
      amountInr: order.amountInr,
      paymentMethod: null,
      status: order.status,
      detail: "Order initialized in Razorpay Test Mode",
      timestamp: new Date().toISOString(),
    });

    setActiveStage("loading_sdk");
    setBanner({
      stage: "loading_sdk",
      borrowingId: order.borrowingId,
      bookTitle: order.bookTitle,
      amountInr: order.amountInr,
      razorpayOrderId: order.razorpayOrderId,
      message: "Loading Razorpay Checkout...",
    });

    let RazorpayCtor;
    try {
      RazorpayCtor = await loadRazorpayCheckoutScript();
    } catch (err) {
      if (mountedRef.current) {
        upsertSessionAttempt({
          key: attemptKey,
          borrowingId: order.borrowingId,
          bookTitle: order.bookTitle,
          razorpayOrderId: order.razorpayOrderId,
          razorpayPaymentId: null,
          amountInr: order.amountInr,
          paymentMethod: null,
          status: "FAILED",
          detail: getErrorMessage(err, "Failed to load Razorpay Checkout SDK."),
          timestamp: new Date().toISOString(),
        });
        setBanner({
          stage: "failed",
          borrowingId: order.borrowingId,
          bookTitle: order.bookTitle,
          amountInr: order.amountInr,
          razorpayOrderId: order.razorpayOrderId,
          message: getErrorMessage(err, "Failed to load Razorpay Checkout SDK."),
        });
      }
      releaseLock();
      return;
    }

    if (!mountedRef.current) {
      inFlightRef.current = false;
      return;
    }

    let terminalEventHandled = false;

    const handleVerification = async (payload: RazorpaySuccessPayload) => {
      if (terminalEventHandled) return;
      terminalEventHandled = true;

      if (
        !payload?.razorpay_payment_id ||
        !payload?.razorpay_order_id ||
        !payload?.razorpay_signature
      ) {
        if (mountedRef.current) {
          setBanner({
            stage: "failed",
            borrowingId: order.borrowingId,
            bookTitle: order.bookTitle,
            amountInr: order.amountInr,
            razorpayOrderId: order.razorpayOrderId,
            message: "Incomplete payment callback received from Razorpay. Fine remains unpaid.",
          });
        }
        releaseLock();
        return;
      }

      if (payload.razorpay_order_id !== order.razorpayOrderId) {
        if (mountedRef.current) {
          setBanner({
            stage: "failed",
            borrowingId: order.borrowingId,
            bookTitle: order.bookTitle,
            amountInr: order.amountInr,
            razorpayOrderId: order.razorpayOrderId,
            razorpayPaymentId: payload.razorpay_payment_id,
            message: "Order ID mismatch in checkout response. Verification aborted for safety.",
          });
        }
        releaseLock();
        return;
      }

      if (mountedRef.current) {
        setActiveStage("verifying");
        setBanner({
          stage: "verifying",
          borrowingId: order.borrowingId,
          bookTitle: order.bookTitle,
          amountInr: order.amountInr,
          razorpayOrderId: payload.razorpay_order_id,
          razorpayPaymentId: payload.razorpay_payment_id,
          message:
            "Payment submitted. Verifying signature and capture status with the library server...",
        });
      }

      try {
        const verified: PaymentTransactionResponse = await paymentsApi.verifyRazorpayPayment(
          authHeader,
          {
            borrowingId: order.borrowingId,
            razorpayOrderId: payload.razorpay_order_id,
            razorpayPaymentId: payload.razorpay_payment_id,
            razorpaySignature: payload.razorpay_signature,
          }
        );

        upsertSessionAttempt({
          key: attemptKey,
          borrowingId: verified.borrowingId,
          bookTitle: verified.bookTitle,
          razorpayOrderId: verified.razorpayOrderId,
          razorpayPaymentId: verified.razorpayPaymentId,
          amountInr: verified.amountInr,
          paymentMethod: verified.paymentMethod,
          status: verified.status,
          detail: verified.status === "CAPTURED" ? "Verified & captured on server" : verified.failureReason,
          timestamp: verified.verifiedAt ?? verified.createdAt,
        });

        await onDataChanged();

        if (mountedRef.current) {
          if (verified.status === "CAPTURED") {
            setBanner({
              stage: "succeeded",
              borrowingId: verified.borrowingId,
              bookTitle: verified.bookTitle,
              amountInr: verified.amountInr,
              razorpayOrderId: verified.razorpayOrderId,
              razorpayPaymentId: verified.razorpayPaymentId,
              paymentMethod: verified.paymentMethod,
              verifiedAt: verified.verifiedAt,
              message: `Payment of ${formatCurrencyInr(verified.amountInr)} verified and recorded for "${verified.bookTitle}".`,
            });
          } else {
            setBanner({
              stage: "verification_pending",
              borrowingId: verified.borrowingId,
              bookTitle: verified.bookTitle,
              amountInr: verified.amountInr,
              razorpayOrderId: verified.razorpayOrderId,
              razorpayPaymentId: verified.razorpayPaymentId,
              paymentMethod: verified.paymentMethod,
              message: `Server returned transaction status "${verified.status}". Fine has not been confirmed paid yet.`,
            });
          }
        }
      } catch (err) {
        const errorText = getErrorMessage(
          err,
          "Unable to verify payment with the backend. Do not worry—if Razorpay charged your account, refresh your fines status or await webhook reconciliation."
        );
        upsertSessionAttempt({
          key: attemptKey,
          borrowingId: order.borrowingId,
          bookTitle: order.bookTitle,
          razorpayOrderId: payload.razorpay_order_id,
          razorpayPaymentId: payload.razorpay_payment_id,
          amountInr: order.amountInr,
          paymentMethod: null,
          status: "CREATED",
          detail: errorText,
          timestamp: new Date().toISOString(),
        });

        try {
          await onDataChanged();
        } catch {
          // Best-effort refresh; keep verification error visible below.
        }

        if (mountedRef.current) {
          setBanner({
            stage: "verification_pending",
            borrowingId: order.borrowingId,
            bookTitle: order.bookTitle,
            amountInr: order.amountInr,
            razorpayOrderId: payload.razorpay_order_id,
            razorpayPaymentId: payload.razorpay_payment_id,
            message: `${errorText} (Ref: ${payload.razorpay_payment_id})`,
          });
        }
      } finally {
        releaseLock();
      }
    };

    try {
      setActiveStage("checkout_open");
      setBanner({
        stage: "checkout_open",
        borrowingId: order.borrowingId,
        bookTitle: order.bookTitle,
        amountInr: order.amountInr,
        razorpayOrderId: order.razorpayOrderId,
        message: `Razorpay Test Checkout is open for "${order.bookTitle}" (${formatCurrencyInr(order.amountInr)}).`,
      });

      const checkout = new RazorpayCtor({
        key: order.keyId,
        amount: order.amountPaise,
        currency: order.currency,
        name: "Smart Library",
        description: `Overdue fine for "${order.bookTitle}" (Borrowing #${order.borrowingId})`,
        order_id: order.razorpayOrderId,
        prefill: {
          name: order.studentName,
          email: order.studentEmail,
        },
        notes: {
          borrowingId: String(order.borrowingId),
        },
        theme: {
          color: "#4f46e5",
        },
        modal: {
          ondismiss: () => {
            if (terminalEventHandled) return;
            terminalEventHandled = true;

            upsertSessionAttempt({
              key: attemptKey,
              borrowingId: order.borrowingId,
              bookTitle: order.bookTitle,
              razorpayOrderId: order.razorpayOrderId,
              razorpayPaymentId: null,
              amountInr: order.amountInr,
              paymentMethod: null,
              status: "CANCELLED",
              detail: "Checkout dismissed before completion",
              timestamp: new Date().toISOString(),
            });

            if (mountedRef.current) {
              setBanner({
                stage: "cancelled",
                borrowingId: order.borrowingId,
                bookTitle: order.bookTitle,
                amountInr: order.amountInr,
                razorpayOrderId: order.razorpayOrderId,
                message:
                  "Payment checkout was closed before completion. No payment was verified and your fine remains UNPAID.",
              });
            }
            releaseLock();
          },
        },
        handler: (response) => {
          void handleVerification(response);
        },
      });

      checkout.on("payment.failed", (failure: RazorpayFailurePayload) => {
        if (terminalEventHandled) return;
        terminalEventHandled = true;

        const failedPaymentId = failure?.error?.metadata?.payment_id ?? null;
        const failedOrderId = failure?.error?.metadata?.order_id ?? order.razorpayOrderId;
        const reason =
          failure?.error?.description ||
          failure?.error?.reason ||
          "Payment attempt failed at Razorpay. You can retry with the same or another payment method.";

        upsertSessionAttempt({
          key: attemptKey,
          borrowingId: order.borrowingId,
          bookTitle: order.bookTitle,
          razorpayOrderId: failedOrderId,
          razorpayPaymentId: failedPaymentId,
          amountInr: order.amountInr,
          paymentMethod: null,
          status: "FAILED",
          detail: reason,
          timestamp: new Date().toISOString(),
        });

        if (mountedRef.current) {
          setBanner({
            stage: "failed",
            borrowingId: order.borrowingId,
            bookTitle: order.bookTitle,
            amountInr: order.amountInr,
            razorpayOrderId: failedOrderId,
            razorpayPaymentId: failedPaymentId,
            message: reason,
          });
        }
        releaseLock();
      });

      checkout.open();
    } catch (err) {
      if (!terminalEventHandled) {
        terminalEventHandled = true;
        if (mountedRef.current) {
          setBanner({
            stage: "failed",
            borrowingId: order.borrowingId,
            bookTitle: order.bookTitle,
            amountInr: order.amountInr,
            razorpayOrderId: order.razorpayOrderId,
            message: getErrorMessage(err, "Unable to open Razorpay Checkout window."),
          });
        }
        releaseLock();
      }
    }
  };

  const retryFineForBanner = banner
    ? fines.find(
        (fine) =>
          fine.borrowingId === banner.borrowingId &&
          fine.paymentStatus === "UNPAID" &&
          (fine.borrowingStatus === "RETURN_REQUESTED" || fine.borrowingStatus === "RETURNED")
      )
    : undefined;

  return (
    <div className="space-y-6">
      {/* Top payment summary & Test Mode security strip */}
      <div className="flex flex-col gap-4 rounded-2xl border border-slate-200 bg-white p-5 shadow-sm sm:flex-row sm:items-center sm:justify-between">
        <div className="space-y-1">
          <div className="flex flex-wrap items-center gap-2">
            <h2 className="text-base font-semibold text-slate-900">Outstanding Fines & Online Payment</h2>
            <Badge variant="info">Razorpay Test Mode</Badge>
          </div>
          <p className="text-xs text-slate-600">
            Online fine payments are verified on the Smart Library server after checkout. Eligible
            borrowings (<span className="font-mono">RETURN_REQUESTED</span> or{" "}
            <span className="font-mono">RETURNED</span>) can be paid online or in person at the
            library desk.
          </p>
        </div>

        <div className="flex items-center gap-4 rounded-xl border border-slate-100 bg-slate-50 px-4 py-3">
          <div>
            <p className="text-xs font-medium text-slate-500">Total Unpaid</p>
            <p className="text-lg font-bold text-slate-900">
              {studentId !== null ? formatCurrencyInr(totalUnpaidAmount) : "—"}
            </p>
          </div>
          <div className="h-8 w-px bg-slate-200" />
          <div>
            <p className="text-xs font-medium text-slate-500">Payable Online</p>
            <p className="text-lg font-bold text-indigo-700">
              {studentId !== null ? eligibleOnlineCount : "—"}
            </p>
          </div>
        </div>
      </div>

      {/* Active / recent payment status feedback banner */}
      {banner && (
        <div
          className={`rounded-2xl border p-4 shadow-sm ${
            banner.stage === "succeeded"
              ? "border-emerald-200 bg-emerald-50 text-emerald-950"
              : banner.stage === "failed"
                ? "border-rose-200 bg-rose-50 text-rose-950"
                : banner.stage === "cancelled" || banner.stage === "verification_pending"
                  ? "border-amber-200 bg-amber-50 text-amber-950"
                  : "border-indigo-200 bg-indigo-50 text-indigo-950"
          }`}
        >
          <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
            <div className="flex items-start gap-3">
              {banner.stage === "succeeded" ? (
                <CheckCircle2 className="mt-0.5 h-5 w-5 shrink-0 text-emerald-600" />
              ) : banner.stage === "failed" ? (
                <AlertCircle className="mt-0.5 h-5 w-5 shrink-0 text-rose-600" />
              ) : banner.stage === "cancelled" || banner.stage === "verification_pending" ? (
                <Clock className="mt-0.5 h-5 w-5 shrink-0 text-amber-600" />
              ) : (
                <ShieldCheck className="mt-0.5 h-5 w-5 shrink-0 text-indigo-600" />
              )}

              <div className="space-y-1 text-sm">
                <p className="font-semibold">
                  {banner.stage === "succeeded"
                    ? "Payment Verified"
                    : banner.stage === "verifying"
                      ? "Verifying Payment with Server..."
                      : banner.stage === "verification_pending"
                        ? "Server Verification Pending"
                        : banner.stage === "cancelled"
                          ? "Checkout Cancelled"
                          : banner.stage === "failed"
                            ? "Payment Failed"
                            : "Online Payment in Progress"}
                </p>
                <p className="text-xs leading-relaxed opacity-90">{banner.message}</p>
                <div className="flex flex-wrap gap-x-4 gap-y-1 pt-1 font-mono text-[11px] opacity-80">
                  <span>Borrowing #{banner.borrowingId}</span>
                  <span>Amount: {formatCurrencyInr(banner.amountInr)}</span>
                  {banner.razorpayOrderId && <span>Order: {banner.razorpayOrderId}</span>}
                  {banner.razorpayPaymentId && <span>Payment: {banner.razorpayPaymentId}</span>}
                  {banner.paymentMethod && <span>Method: {banner.paymentMethod.toUpperCase()}</span>}
                  {banner.verifiedAt && <span>Verified: {formatDateTime(banner.verifiedAt)}</span>}
                </div>
              </div>
            </div>

            <div className="flex shrink-0 items-center gap-2">
              {banner.stage === "verification_pending" && (
                <button
                  type="button"
                  onClick={() => void onDataChanged()}
                  disabled={isBusy}
                  className="inline-flex items-center gap-1.5 rounded-lg border border-amber-300 bg-white px-3 py-1.5 text-xs font-semibold text-amber-900 hover:bg-amber-100 disabled:opacity-60"
                >
                  <RefreshCw className="h-3.5 w-3.5" />
                  <span>Refresh Fines</span>
                </button>
              )}
              {(banner.stage === "failed" || banner.stage === "cancelled") && retryFineForBanner && (
                <button
                  type="button"
                  onClick={() => void handlePayOnline(retryFineForBanner)}
                  disabled={isBusy}
                  className="inline-flex items-center gap-1.5 rounded-lg bg-indigo-600 px-3 py-1.5 text-xs font-semibold text-white hover:bg-indigo-700 disabled:opacity-60"
                >
                  <CreditCard className="h-3.5 w-3.5" />
                  <span>Retry Payment</span>
                </button>
              )}
              {!isBusy && (
                <button
                  type="button"
                  onClick={() => setBanner(null)}
                  className="rounded-lg px-2 py-1 text-xs font-medium opacity-70 hover:opacity-100"
                >
                  Dismiss
                </button>
              )}
            </div>
          </div>
        </div>
      )}

      {/* Fines listing table */}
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
                <th className="px-4 py-3.5">Status</th>
                <th className="px-4 py-3.5">Transaction Ref</th>
                <th className="px-4 py-3.5 text-right">Action</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {studentId === null ? (
                <tr>
                  <td colSpan={8} className="px-4 py-8 text-center text-slate-500">
                    Link your Student ID above to view and pay your fine records.
                  </td>
                </tr>
              ) : fines.length === 0 ? (
                <tr>
                  <td colSpan={8} className="px-4 py-8 text-center text-slate-500">
                    You have no overdue fines.
                  </td>
                </tr>
              ) : (
                fines.map((fine) => {
                  const isThisActive = activeBorrowingId === fine.borrowingId && isBusy;
                  const lastAttempt = latestAttemptForBorrowing(fine.borrowingId);
                  const canPayOnline =
                    fine.paymentStatus === "UNPAID" &&
                    fine.fineAmount > 0 &&
                    (fine.borrowingStatus === "RETURN_REQUESTED" ||
                      fine.borrowingStatus === "RETURNED");

                  return (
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
                          <p className="text-amber-700">Active borrowing</p>
                        )}
                      </td>
                      <td className="px-4 py-3 font-semibold text-slate-700">{fine.overdueDays}</td>
                      <td className="px-4 py-3 font-semibold text-slate-900">
                        <span className="inline-flex items-center gap-0.5">
                          <IndianRupee className="h-3.5 w-3.5 text-slate-500" />
                          {formatCurrencyInr(fine.fineAmount).replace(/^₹\s?/, "")}
                        </span>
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
                      <td className="px-4 py-3 text-xs text-slate-600">
                        {lastAttempt ? (
                          <div className="space-y-0.5">
                            <p className="font-mono text-[11px] text-slate-800">
                              {lastAttempt.razorpayPaymentId ?? lastAttempt.razorpayOrderId ?? "—"}
                            </p>
                            <p className="text-[11px] text-slate-500">
                              {lastAttempt.status}
                              {lastAttempt.paymentMethod
                                ? ` · ${lastAttempt.paymentMethod.toUpperCase()}`
                                : ""}
                            </p>
                          </div>
                        ) : fine.paymentStatus === "PAID" ? (
                          <span className="text-xs text-emerald-700">Settled in records</span>
                        ) : (
                          <span className="text-xs text-slate-400">—</span>
                        )}
                      </td>
                      <td className="px-4 py-3 text-right">
                        {fine.paymentStatus === "PAID" ? (
                          <span className="inline-flex items-center gap-1 text-xs font-medium text-emerald-700">
                            <CheckCircle2 className="h-3.5 w-3.5" />
                            Paid
                          </span>
                        ) : canPayOnline ? (
                          <button
                            type="button"
                            disabled={isBusy}
                            onClick={() => void handlePayOnline(fine)}
                            className="inline-flex items-center gap-1.5 rounded-lg bg-indigo-600 px-3 py-1.5 text-xs font-semibold text-white hover:bg-indigo-700 disabled:cursor-not-allowed disabled:opacity-60"
                          >
                            <CreditCard className="h-3.5 w-3.5" />
                            <span>
                              {isThisActive
                                ? activeStage === "verifying"
                                  ? "Verifying..."
                                  : activeStage === "checkout_open"
                                    ? "Checkout Open..."
                                    : "Starting..."
                                : lastAttempt &&
                                    (lastAttempt.status === "FAILED" ||
                                      lastAttempt.status === "CANCELLED")
                                  ? "Retry Pay Online"
                                  : "Pay Online"}
                            </span>
                          </button>
                        ) : fine.paymentStatus === "UNPAID" ? (
                          <div className="flex flex-col items-end gap-1">
                            <span className="text-[11px] font-medium text-amber-700">
                              Return request required first
                            </span>
                            {onGoToBorrowings && (
                              <button
                                type="button"
                                onClick={onGoToBorrowings}
                                className="text-[11px] font-semibold text-indigo-600 hover:underline"
                              >
                                Go to My Borrowings
                              </button>
                            )}
                          </div>
                        ) : (
                          <span className="text-xs text-slate-400">—</span>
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

      {/* Session payment attempts & transaction status */}
      <div className="overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-sm">
        <div className="border-b border-slate-100 px-5 py-3.5 flex flex-col gap-1 sm:flex-row sm:items-center sm:justify-between">
          <div>
            <h3 className="text-sm font-semibold text-slate-900">
              Session Online Payment Attempts
            </h3>
            <p className="text-xs text-slate-500">
              Tracks Razorpay order creation, checkout callbacks, and server verification results in
              this session.
            </p>
          </div>
          <span className="text-[11px] text-slate-400">
            Authoritative paid status is always reflected in the fines table above.
          </span>
        </div>

        {sessionAttempts.length === 0 ? (
          <div className="px-5 py-6 text-center text-xs text-slate-500">
            No online payment attempts initiated in this session yet.
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="min-w-full divide-y divide-slate-200 text-left text-xs">
              <thead className="bg-slate-50 font-semibold uppercase tracking-wider text-slate-500">
                <tr>
                  <th className="px-4 py-3">Borrowing</th>
                  <th className="px-4 py-3">Order ID</th>
                  <th className="px-4 py-3">Payment ID</th>
                  <th className="px-4 py-3">Amount</th>
                  <th className="px-4 py-3">Method</th>
                  <th className="px-4 py-3">Status</th>
                  <th className="px-4 py-3">Details</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {sessionAttempts.map((attempt) => (
                  <tr key={attempt.key} className="hover:bg-slate-50/60">
                    <td className="px-4 py-2.5">
                      <span className="font-mono text-slate-500">#{attempt.borrowingId}</span>{" "}
                      <span className="font-medium text-slate-900">{attempt.bookTitle}</span>
                    </td>
                    <td className="px-4 py-2.5 font-mono text-slate-700">
                      {attempt.razorpayOrderId ?? "—"}
                    </td>
                    <td className="px-4 py-2.5 font-mono text-slate-700">
                      {attempt.razorpayPaymentId ?? "—"}
                    </td>
                    <td className="px-4 py-2.5 font-semibold text-slate-900">
                      {formatCurrencyInr(attempt.amountInr)}
                    </td>
                    <td className="px-4 py-2.5 uppercase text-slate-600">
                      {attempt.paymentMethod ?? "—"}
                    </td>
                    <td className="px-4 py-2.5">
                      <Badge
                        variant={
                          attempt.status === "CAPTURED"
                            ? "success"
                            : attempt.status === "FAILED"
                              ? "danger"
                              : attempt.status === "CANCELLED"
                                ? "warning"
                                : "info"
                        }
                      >
                        {attempt.status}
                      </Badge>
                    </td>
                    <td className="px-4 py-2.5 text-slate-600">
                      {attempt.detail ?? formatDateTime(attempt.timestamp)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>

      {studentId !== null && (
        <Alert
          variant="info"
          message="Note: Prior-session Razorpay transaction logs are not exposed via a student payment-history GET endpoint yet; settled fine status in the table above reflects authoritative backend records, and cash verification remains available at the library desk."
        />
      )}
    </div>
  );
}
