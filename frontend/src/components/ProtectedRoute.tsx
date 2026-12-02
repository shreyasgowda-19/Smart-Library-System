"use client";

import React, { useEffect } from "react";
import { useRouter } from "next/navigation";
import { getDashboardPathForRole, useAuth } from "@/context/AuthContext";
import type { UserRole } from "@/types/library";

interface ProtectedRouteProps {
  allowedRoles: UserRole[];
  children: React.ReactNode;
}

export function ProtectedRoute({ allowedRoles, children }: ProtectedRouteProps) {
  const { session } = useAuth();
  const router = useRouter();

  useEffect(() => {
    if (!session) {
      router.replace("/login");
      return;
    }
    if (!allowedRoles.includes(session.role)) {
      router.replace(getDashboardPathForRole(session.role));
    }
  }, [session, allowedRoles, router]);

  if (!session || !allowedRoles.includes(session.role)) {
    return (
      <div className="min-h-screen flex items-center justify-center bg-slate-50 text-slate-600">
        <div className="flex items-center gap-3 rounded-xl bg-white px-5 py-4 shadow-sm border border-slate-200">
          <div className="h-4 w-4 animate-spin rounded-full border-2 border-indigo-600 border-t-transparent" />
          <span className="text-sm font-medium">Verifying session access...</span>
        </div>
      </div>
    );
  }

  return <>{children}</>;
}
