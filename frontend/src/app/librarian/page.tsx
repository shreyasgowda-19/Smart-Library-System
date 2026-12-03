"use client";

import React, { useCallback, useEffect, useState } from "react";
import {
  ArrowRightLeft,
  BookOpen,
  CalendarClock,
  IndianRupee,
  LayoutDashboard,
} from "lucide-react";
import { ProtectedRoute } from "@/components/ProtectedRoute";
import { DashboardShell, type NavTab } from "@/components/ui/DashboardShell";
import { StatCard } from "@/components/ui/StatCard";
import { Alert } from "@/components/ui/Alert";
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
  reservationsApi,
  usersApi,
} from "@/lib/api-client";
import { formatCurrencyInr } from "@/lib/format";
import type {
  BookResponse,
  BorrowingResponse,
  FineResponse,
  ReservationResponse,
  UserResponse,
} from "@/types/library";

const LIBRARIAN_TABS: NavTab[] = [
  { id: "overview", label: "Overview", icon: <LayoutDashboard className="h-4 w-4" /> },
  { id: "books", label: "Books", icon: <BookOpen className="h-4 w-4" /> },
  { id: "borrowings", label: "Issue & Return", icon: <ArrowRightLeft className="h-4 w-4" /> },
  { id: "reservations", label: "Reservations", icon: <CalendarClock className="h-4 w-4" /> },
  { id: "fines", label: "Overdue & Fines", icon: <IndianRupee className="h-4 w-4" /> },
];

function LibrarianDashboardContent() {
  const { session } = useAuth();
  const authHeader = session?.authHeader ?? "";

  const [activeTab, setActiveTab] = useState("overview");
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [books, setBooks] = useState<BookResponse[]>([]);
  const [students, setStudents] = useState<UserResponse[]>([]);
  const [borrowings, setBorrowings] = useState<BorrowingResponse[]>([]);
  const [overdueBorrowings, setOverdueBorrowings] = useState<BorrowingResponse[]>([]);
  const [reservations, setReservations] = useState<ReservationResponse[]>([]);
  const [pendingReservations, setPendingReservations] = useState<ReservationResponse[]>([]);
  const [fines, setFines] = useState<FineResponse[]>([]);

  const fetchLibrarianData = useCallback(async () => {
    const [
      booksData,
      studentsData,
      borrowingsData,
      overdueData,
      reservationsData,
      pendingData,
      finesData,
    ] = await Promise.all([
      booksApi.getAll(authHeader),
      usersApi.getAll(authHeader, "STUDENT"),
      borrowingsApi.getAll(authHeader),
      borrowingsApi.getOverdue(authHeader),
      reservationsApi.getAll(authHeader),
      reservationsApi.getPending(authHeader),
      finesApi.getAll(authHeader),
    ]);
    return {
      booksData,
      studentsData,
      borrowingsData,
      overdueData,
      reservationsData,
      pendingData,
      finesData,
    };
  }, [authHeader]);

  const applyLibrarianData = useCallback(
    (data: Awaited<ReturnType<typeof fetchLibrarianData>>) => {
      setBooks(data.booksData);
      setStudents(data.studentsData);
      setBorrowings(data.borrowingsData);
      setOverdueBorrowings(data.overdueData);
      setReservations(data.reservationsData);
      setPendingReservations(data.pendingData);
      setFines(data.finesData);
    },
    []
  );

  const loadAll = useCallback(async () => {
    if (!authHeader) return;
    setLoading(true);
    setError(null);
    try {
      const data = await fetchLibrarianData();
      applyLibrarianData(data);
    } catch (err) {
      setError(getErrorMessage(err, "Failed to load librarian workspace."));
    } finally {
      setLoading(false);
    }
  }, [authHeader, fetchLibrarianData, applyLibrarianData]);

  useEffect(() => {
    if (!authHeader) return;
    let active = true;
    fetchLibrarianData()
      .then((data) => {
        if (!active) return;
        setError(null);
        applyLibrarianData(data);
      })
      .catch((err) => {
        if (!active) return;
        setError(getErrorMessage(err, "Failed to load librarian workspace."));
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [authHeader, fetchLibrarianData, applyLibrarianData]);

  const unpaidFinesTotal = fines
    .filter((f) => f.paymentStatus === "UNPAID")
    .reduce((sum, f) => sum + Number(f.fineAmount), 0);
  const availableCopies = books.reduce((sum, b) => sum + b.availableCopies, 0);

  return (
    <DashboardShell
      title="Librarian Dashboard"
      subtitle="Manage book inventory, issue and return books, process reservations, and track fines."
      tabs={LIBRARIAN_TABS}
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

      {loading && books.length === 0 ? (
        <div className="rounded-2xl border border-slate-200 bg-white p-12 text-center text-sm text-slate-500">
          Loading catalog and circulation records...
        </div>
      ) : (
        <>
          {activeTab === "overview" && (
            <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
              <StatCard
                label="Catalog Titles"
                value={books.length}
                subtext={`${availableCopies} copies ready to issue`}
                icon={<BookOpen className="h-5 w-5" />}
                accent="indigo"
              />
              <StatCard
                label="Overdue Books"
                value={overdueBorrowings.length}
                subtext={`${borrowings.filter((b) => b.status !== "RETURNED").length} active borrowings`}
                icon={<ArrowRightLeft className="h-5 w-5" />}
                accent={overdueBorrowings.length > 0 ? "rose" : "emerald"}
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
                value={formatCurrencyInr(unpaidFinesTotal)}
                subtext={`${fines.filter((f) => f.paymentStatus === "UNPAID").length} unpaid record(s)`}
                icon={<IndianRupee className="h-5 w-5" />}
                accent="rose"
              />
            </div>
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
              canApproveReturns={false}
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
              onDataChanged={loadAll}
            />
          )}
        </>
      )}
    </DashboardShell>
  );
}

export default function LibrarianPage() {
  return (
    <ProtectedRoute allowedRoles={["LIBRARIAN"]}>
      <LibrarianDashboardContent />
    </ProtectedRoute>
  );
}
