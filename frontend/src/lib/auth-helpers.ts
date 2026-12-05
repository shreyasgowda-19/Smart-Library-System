import type { AuthSession, UserRole } from "@/types/library";

export function normalizeLoginIdentifier(identifier: string): string {
  const trimmed = identifier.trim();
  if (!trimmed) {
    return "";
  }
  return trimmed.includes("@") ? trimmed.toLowerCase() : trimmed.toUpperCase();
}

export type LoginValidationResult =
  | {
      ok: true;
      identifier: string;
      parsedStudentId?: number;
    }
  | {
      ok: false;
      error: string;
    };

export function validateLoginInput(
  identifierInput: string,
  password: string,
  studentIdInput = ""
): LoginValidationResult {
  const identifier = normalizeLoginIdentifier(identifierInput);
  if (!identifier) {
    return { ok: false, error: "Please enter your USN or email address." };
  }
  if (identifier.includes("@") && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(identifier)) {
    return { ok: false, error: "Please enter a valid email address or USN." };
  }
  if (!password) {
    return { ok: false, error: "Please enter your password." };
  }

  let parsedStudentId: number | undefined;
  if (studentIdInput.trim()) {
    const n = Number.parseInt(studentIdInput.trim(), 10);
    if (!Number.isInteger(n) || n <= 0) {
      return { ok: false, error: "Student ID must be a positive number." };
    }
    parsedStudentId = n;
  }

  return { ok: true, identifier, parsedStudentId };
}

export function validatePasswordChangeInput(
  currentPassword: string,
  newPassword: string,
  confirmPassword: string
): string | null {
  if (!currentPassword) {
    return "Please enter your current password.";
  }
  if (newPassword.length < 8 || newPassword.length > 72) {
    return "New password must be between 8 and 72 characters.";
  }
  if (newPassword !== confirmPassword) {
    return "New password and confirmation do not match.";
  }
  if (newPassword === currentPassword) {
    return "New password must be different from your current password.";
  }
  return null;
}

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

export function getPostAuthPath(
  session: Pick<AuthSession, "role" | "mustChangePassword">
): string {
  if (session.mustChangePassword) {
    return "/change-password";
  }
  return getDashboardPathForRole(session.role);
}
