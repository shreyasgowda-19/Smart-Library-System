"use client";

import React, { createContext, useCallback, useContext, useMemo, useState } from "react";
import {
  ApiError,
  authApi,
  borrowingsApi,
  createBasicAuthHeader,
} from "@/lib/api-client";
import {
  getDashboardPathForRole,
  getPostAuthPath,
  normalizeLoginIdentifier,
} from "@/lib/auth-helpers";
import type { AuthProfileResponse, AuthSession } from "@/types/library";

export { getDashboardPathForRole, getPostAuthPath };

interface AuthContextValue {
  session: AuthSession | null;
  login: (identifier: string, password: string, optionalStudentId?: number) => Promise<AuthSession>;
  changePassword: (
    currentPassword: string,
    newPassword: string,
    confirmPassword: string
  ) => Promise<AuthSession>;
  logout: () => void;
  linkStudentId: (studentId: number) => Promise<void>;
  attachStudentIdentity: (studentId: number, fullName: string) => void;
}

const AuthContext = createContext<AuthContextValue | undefined>(undefined);

function buildSessionFromProfile(profile: AuthProfileResponse, authHeader: string): AuthSession {
  return {
    userId: profile.id,
    fullName: profile.fullName,
    email: profile.email,
    usn: profile.usn,
    usnProvisional: profile.usnProvisional,
    mustChangePassword: profile.mustChangePassword,
    role: profile.role,
    authHeader,
  };
}

export function AuthProvider({ children }: { children: React.ReactNode }) {
  // Credentials remain strictly in React memory; never written to localStorage or cookies.
  const [session, setSession] = useState<AuthSession | null>(null);

  const login = useCallback(
    async (identifier: string, password: string, optionalStudentId?: number): Promise<AuthSession> => {
      const normalizedIdentifier = normalizeLoginIdentifier(identifier);
      const authHeader = createBasicAuthHeader(normalizedIdentifier, password);

      // Step 1: Verify HTTP Basic credentials (email or USN) and fetch canonical profile.
      const profile = await authApi.me(authHeader);

      if (
        profile.role === "STUDENT" &&
        optionalStudentId !== undefined &&
        optionalStudentId !== profile.id
      ) {
        throw new ApiError(
          403,
          "The provided Student ID does not belong to this student account."
        );
      }

      const nextSession = buildSessionFromProfile(profile, authHeader);
      setSession(nextSession);
      return nextSession;
    },
    []
  );

  const changePassword = useCallback(
    async (
      currentPassword: string,
      newPassword: string,
      confirmPassword: string
    ): Promise<AuthSession> => {
      if (!session) {
        throw new Error("You must be signed in.");
      }
      const updatedProfile = await authApi.changePassword(session.authHeader, {
        currentPassword,
        newPassword,
        confirmPassword,
      });
      // Recompute HTTP Basic header using canonical email and the newly set password.
      const nextAuthHeader = createBasicAuthHeader(updatedProfile.email, newPassword);
      const updatedSession = buildSessionFromProfile(updatedProfile, nextAuthHeader);
      setSession(updatedSession);
      return updatedSession;
    },
    [session]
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
      changePassword,
      logout,
      linkStudentId,
      attachStudentIdentity,
    }),
    [session, login, changePassword, logout, linkStudentId, attachStudentIdentity]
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
