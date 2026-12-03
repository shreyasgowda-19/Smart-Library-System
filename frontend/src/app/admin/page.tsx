"use client";

import React, { useCallback, useEffect, useState } from "react";
import {
  ArrowRightLeft,
  BellRing,
  BookOpen,
  CalendarClock,
  IndianRupee,
  LayoutDashboard,
  Users,
} from "lucide-react";
import { ProtectedRoute } from "@/components/ProtectedRoute";
import { DashboardShell, type NavTab } from "@/components/ui/DashboardShell";
import { StatCard } from "@/components/ui/StatCard";
import { Alert } from "@/components/ui/Alert";
import { UserManagementPanel } from "@/components/panels/UserManagementPanel";
import { BookCatalogPanel } from "@/components/panels/BookCatalogPanel";
import { BorrowingManagementPanel } from "@/components/panels/BorrowingManagementPanel";
import { ReservationManagementPanel } from "@/components/panels/ReservationManagementPanel";
import { FineManagementPanel } from "@/components/panels/FineManagementPanel";
import { useAuth } from "@/context/AuthContext";
import {
  booksApi,
  borrowingsApi,
  finesApi,
  getErrorMessage,
  notificationsApi,
  reservationsApi,
  usersApi,
} from "@/lib/api-client";
import { formatCurrencyInr } from "@/lib/format";
import type {
  BookResponse,
  BorrowingResponse,
  FineResponse,
  FineSummaryResponse,
  NotificationRunResponse,
  ReservationResponse,
  UserResponse,
} from "@/types/library";

const ADMIN_TABS: NavTab[] = [
  { id: "overview", label: "Overview", icon: <LayoutDashboard className="h-4 w-4" /> },
  { id: "users", label: "Users", icon: <Users className="h-4 w-4" /> },
  { id: "books", label: "Books", icon: <BookOpen className="h-4 w-4" /> },
  { id: "borrowings", label: "Borrowings", icon: <ArrowRightLeft className="h-4 w-4" /> },
  { id: "reservations", label: "Reservations", icon: <CalendarClock className="h-4 w-4" /> },
  { id: "fines", label: "Fines", icon: <IndianRupee className="h-4 w-4" /> },
];

function AdminDashboardContent() {
  const { session } = useAuth();
  const authHeader = session?.authHeader ?? "";

  const [activeTab, setActiveTab] = useState("overview");
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [users, setUsers] = useState<UserResponse[]>([]);
  const [books, setBooks] = useState<BookResponse[]>([]);
  const [borrowings, setBorrowings] = useState<BorrowingResponse[]>([]);
  const [overdueBorrowings, setOverdueBorrowings] = useState<BorrowingResponse[]>([]);
  const [reservations, setReservations] = useState<ReservationResponse[]>([]);
  const [pendingReservations, setPendingReservations] = useState<ReservationResponse[]>([]);
  const [fines, setFines] = useState<FineResponse[]>([]);
  const [fineSummary, setFineSummary] = useState<FineSummaryResponse | null>(null);

  const [triggeringNotifications, setTriggeringNotifications] = useState(false);
  const [notificationResult, setNotificationResult] = useState<NotificationRunResponse | null>(
    null
  );

  const fetchAdminData = useCallback(async () => {
    const [
      usersData,
      booksData,
      borrowingsData,
      overdueData,
      reservationsData,
      pendingData,
      finesData,
      summaryData,
    ] = await Promise.all([
      usersApi.getAll(authHeader),
      booksApi.getAll(authHeader),
      borrowingsApi.getAll(authHeader),
      borrowingsApi.getOverdue(authHeader),
      reservationsApi.getAll(authHeader),
      reservationsApi.getPending(authHeader),
      finesApi.getAll(authHeader),
      finesApi.getSummary(authHeader),
    ]);
    return {
      usersData,
      booksData,
      borrowingsData,
      overdueData,
      reservationsData,
      pendingData,
      finesData,
      summaryData,
    };
  }, [authHeader]);

  const applyAdminData = useCallback(
    (data: Awaited<ReturnType<typeof fetchAdminData>>) => {
      setUsers(data.usersData);
      setBooks(data.booksData);
      setBorrowings(data.borrowingsData);
      setOverdueBorrowings(data.overdueData);
      setReservations(data.reservationsData);
      setPendingReservations(data.pendingData);
      setFines(data.finesData);
      setFineSummary(data.summaryData);
    },
    []
  );

  const loadAll = useCallback(async () => {
    if (!authHeader) return;
    setLoading(true);
    setError(null);
    try {
      const data = await fetchAdminData();
      applyAdminData(data);
    } catch (err) {
      setError(getErrorMessage(err, "Failed to load admin dashboard data."));
    } finally {
      setLoading(false);
    }
  }, [authHeader, fetchAdminData, applyAdminData]);

  useEffect(() => {
    if (!authHeader) return;
    let active = true;
    fetchAdminData()
      .then((data) => {
        if (!active) return;
        setError(null);
        applyAdminData(data);
      })
      .catch((err) => {
        if (!active) return;
        setError(getErrorMessage(err, "Failed to load admin dashboard data."));
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [authHeader, fetchAdminData, applyAdminData]);

  const handleTriggerNotifications = async () => {
    setError(null);
    setTriggeringNotifications(true);
    try {
      const res = await notificationsApi.trigger(authHeader);
      setNotificationResult(res);
    } catch (err) {
      setError(getErrorMessage(err, "Unable to trigger notifications."));
    } finally {
      setTriggeringNotifications(false);
    }
  };

  const students = users.filter((u) => u.role === "STUDENT");
  const librarians = users.filter((u) => u.role === "LIBRARIAN");
  const totalCopies = books.reduce((sum, b) => sum + b.totalCopies, 0);
  const availableCopies = books.reduce((sum, b) => sum + b.availableCopies, 0);
  const activeBorrowingsCount = borrowings.filter((b) => b.status !== "RETURNED").length;

  return (
    <DashboardShell
      title="Administrator Dashboard"
      subtitle="Manage users, catalog, circulation, fine reports, and email notifications."
      tabs={ADMIN_TABS}
      activeTab={activeTab}
      onTabChange={setActiveTab}
      onRefresh={() => void loadAll()}
      isRefreshing={loading}
    >
      {error && (
        <div className="mb-6">
          <Alert variant="error" message={error} onClose={() => setError(null)} />
        </div>
      )}

      {loading && books.length === 0 && users.length === 0 ? (
        <div className="rounded-2xl border border-slate-200 bg-white p-12 text-center text-sm text-slate-500">
          Loading library operations data...
        </div>
      ) : (
        <>
          {activeTab === "overview" && (
            <div className="space-y-6">
              <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
                <StatCard
                  label="Books Catalog"
                  value={books.length}
                  subtext={`${availableCopies} of ${totalCopies} copies available`}
                  icon={<BookOpen className="h-5 w-5" />}
                  accent="indigo"
                />
                <StatCard
                  label="Students"
                  value={students.length}
                  subtext={`${users.length} total accounts`}
                  icon={<Users className="h-5 w-5" />}
                  accent="emerald"
                />
                <StatCard
                  label="Librarians"
                  value={librarians.length}
                  subtext="Staff accounts"
                  icon={<Users className="h-5 w-5" />}
                  accent="amber"
                />
                <StatCard
                  label="Active Borrowings"
                  value={activeBorrowingsCount}
                  subtext={`${overdueBorrowings.length} overdue (${borrowings.length} total)`}
                  icon={<ArrowRightLeft className="h-5 w-5" />}
                  accent={overdueBorrowings.length > 0 ? "rose" : "slate"}
                />
                <StatCard
                  label="Pending Reservations"
                  value={pendingReservations.length}
                  subtext={`${reservations.length} total reservations`}
                  icon={<CalendarClock className="h-5 w-5" />}
                  accent="amber"
                />
                <StatCard
                  label="Unpaid Fines"
                  value={formatCurrencyInr(fineSummary?.totalUnpaidAmount ?? 0)}
                  subtext={`${fineSummary?.unpaidCount ?? 0} unpaid / ${formatCurrencyInr(
                    fineSummary?.totalPaidAmount ?? 0
                  )} collected`}
                  icon={<IndianRupee className="h-5 w-5" />}
                  accent="rose"
                />
              </div>

              <div className="rounded-2xl border border-slate-200 bg-white p-6 shadow-sm space-y-4">
                <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
                  <div>
                    <h3 className="text-base font-semibold text-slate-900">
                      Due-Date & Overdue Email Notifications
                    </h3>
                    <p className="mt-1 text-sm text-slate-500">
                      Trigger scheduled reminder dispatch immediately. If SMTP is not configured, the
                      backend safely skips sending without errors.
                    </p>
                  </div>
                  <button
                    type="button"
                    disabled={triggeringNotifications}
                    onClick={handleTriggerNotifications}
                    className="inline-flex items-center gap-2 self-start rounded-xl bg-indigo-600 px-4 py-2.5 text-sm font-semibold text-white shadow-sm hover:bg-indigo-700 disabled:opacity-60 transition"
                  >
                    <BellRing className="h-4 w-4" />
                    <span>
                      {triggeringNotifications ? "Running..." : "Trigger Email Notifications"}
                    </span>
                  </button>
                </div>

                {notificationResult && (
                  <Alert
                    variant={notificationResult.smtpConfigured ? "success" : "info"}
                    message={
                      notificationResult.smtpConfigured
                        ? `Notification run finished: ${notificationResult.dueSoonRemindersSent} due-soon reminder(s) and ${notificationResult.overdueNoticesSent} overdue notice(s) sent (${notificationResult.skippedCount} skipped).`
                        : "SMTP is not configured on the backend (MAIL_HOST is empty). Notifications were skipped safely."
                    }
                    onClose={() => setNotificationResult(null)}
                  />
                )}
              </div>
            </div>
          )}

          {activeTab === "users" && (
            <UserManagementPanel
              authHeader={authHeader}
              users={users}
              onUsersChanged={loadAll}
            />
          )}

          {activeTab === "books" && (
            <BookCatalogPanel
              authHeader={authHeader}
              books={books}
              canManage={true}
              onBooksChanged={loadAll}
            />
          )}

          {activeTab === "borrowings" && (
            <BorrowingManagementPanel
              authHeader={authHeader}
              borrowings={borrowings}
              overdueBorrowings={overdueBorrowings}
              books={books}
              students={students}
              canApproveReturns={true}
              onDataChanged={loadAll}
            />
          )}

          {activeTab === "reservations" && (
            <ReservationManagementPanel
              authHeader={authHeader}
              reservations={reservations}
              pendingReservations={pendingReservations}
              onDataChanged={loadAll}
            />
          )}

          {activeTab === "fines" && (
            <FineManagementPanel
              authHeader={authHeader}
              fines={fines}
              summary={fineSummary}
              onDataChanged={loadAll}
            />
          )}
        </>
      )}
    </DashboardShell>
  );
}

export default function AdminPage() {
  return (
    <ProtectedRoute allowedRoles={["ADMIN"]}>
      <AdminDashboardContent />
    </ProtectedRoute>
  );
}
