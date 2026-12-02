"use client";

import React, { createContext, useCallback, useContext, useMemo, useState } from "react";
import {
  ApiError,
  booksApi,
  borrowingsApi,
  createBasicAuthHeader,
  finesApi,
  usersApi,
} from "@/lib/api-client";
import type { AuthSession, UserRole } from "@/types/library";

interface AuthContextValue {
  session: AuthSession | null;
  login: (email: string, password: string, optionalStudentId?: number) => Promise<AuthSession>;
  logout: () => void;
  linkStudentId: (studentId: number) => Promise<void>;
  attachStudentIdentity: (studentId: number, fullName: string) => void;
}

const AuthContext = createContext<AuthContextValue | undefined>(undefined);

export function getDashboardPathForRole(role: UserRole): string {
  switch (role) {
    case "ADMIN":
      return "/admin";
    case "LIBRARIAN":
      return "/librarian";
    case "STUDENT":
      return "/student";
  }
}

export function AuthProvider({ children }: { children: React.ReactNode }) {
  // Credentials remain strictly in React memory; never written to localStorage or cookies.
  const [session, setSession] = useState<AuthSession | null>(null);

  const login = useCallback(
    async (email: string, password: string, optionalStudentId?: number): Promise<AuthSession> => {
      const normalizedEmail = email.trim().toLowerCase();
      const authHeader = createBasicAuthHeader(normalizedEmail, password);

      // Step 1: Verify HTTP Basic credentials against an endpoint accessible to all roles.
      await booksApi.getAll(authHeader);

      // Step 2: Determine role from existing backend role-protected endpoints.
      let detectedRole: UserRole = "STUDENT";
      let userId: number | null = null;
      let fullName = normalizedEmail;

      try {
        await finesApi.getSummary(authHeader);
        detectedRole = "ADMIN";
      } catch (err) {
        if (err instanceof ApiError && err.status === 403) {
          try {
            const users = await usersApi.getAll(authHeader);
            detectedRole = "LIBRARIAN";
            const matched = users.find((u) => u.email.toLowerCase() === normalizedEmail);
            if (matched) {
              userId = matched.id;
              fullName = matched.fullName;
            }
          } catch (userErr) {
            if (userErr instanceof ApiError && userErr.status === 403) {
              detectedRole = "STUDENT";
            } else {
              throw userErr;
            }
          }
        } else {
          throw err;
        }
      }

      if (detectedRole === "ADMIN") {
        const users = await usersApi.getAll(authHeader);
        const matched = users.find((u) => u.email.toLowerCase() === normalizedEmail);
        if (matched) {
          userId = matched.id;
          fullName = matched.fullName;
        }
      }

      if (detectedRole === "STUDENT" && optionalStudentId !== undefined) {
        try {
          const history = await borrowingsApi.getByStudent(authHeader, optionalStudentId);
          userId = optionalStudentId;
          if (history.length > 0) {
            fullName = history[0].studentName;
          }
        } catch (err) {
          if (err instanceof ApiError && err.status === 403) {
            throw new ApiError(
              403,
              "The provided Student ID does not belong to this student account."
            );
          }
          throw err;
        }
      }

      const nextSession: AuthSession = {
        userId,
        fullName,
        email: normalizedEmail,
        role: detectedRole,
        authHeader,
      };
      setSession(nextSession);
      return nextSession;
    },
    []
  );

  const linkStudentId = useCallback(
    async (studentId: number): Promise<void> => {
      if (!session) {
        throw new Error("You must be signed in.");
      }
      const history = await borrowingsApi.getByStudent(session.authHeader, studentId);
      setSession((prev) => {
        if (!prev) return prev;
        return {
          ...prev,
          userId: studentId,
          fullName: history.length > 0 ? history[0].studentName : prev.fullName,
        };
      });
    },
    [session]
  );

  const attachStudentIdentity = useCallback((studentId: number, fullName: string) => {
    setSession((prev) => {
      if (!prev) return prev;
      return {
        ...prev,
        userId: studentId,
        fullName: fullName || prev.fullName,
      };
    });
  }, []);

  const logout = useCallback(() => {
    setSession(null);
  }, []);

  const value = useMemo<AuthContextValue>(
    () => ({
      session,
      login,
      logout,
      linkStudentId,
      attachStudentIdentity,
    }),
    [session, login, logout, linkStudentId, attachStudentIdentity]
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error("useAuth must be used within an AuthProvider");
  }
  return ctx;
}
