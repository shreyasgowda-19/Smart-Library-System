"use client";

import React, { useState } from "react";
import { KeyRound, Plus, UserPlus } from "lucide-react";
import { getErrorMessage, usersApi } from "@/lib/api-client";
import { formatDate } from "@/lib/format";
import type { UserResponse, UserRole } from "@/types/library";
import { Alert } from "@/components/ui/Alert";
import { Badge } from "@/components/ui/Badge";

interface UserManagementPanelProps {
  authHeader: string;
  users: UserResponse[];
  onUsersChanged: () => Promise<void>;
}

const ROLE_BADGE: Record<UserRole, "info" | "warning" | "success"> = {
  ADMIN: "info",
  LIBRARIAN: "warning",
  STUDENT: "success",
};

export function UserManagementPanel({
  authHeader,
  users,
  onUsersChanged,
}: UserManagementPanelProps) {
  const [roleFilter, setRoleFilter] = useState<UserRole | "ALL">("ALL");
  const [showCreateForm, setShowCreateForm] = useState(false);

  const [fullName, setFullName] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [role, setRole] = useState<UserRole>("STUDENT");

  const [resetTarget, setResetTarget] = useState<UserResponse | null>(null);
  const [newPassword, setNewPassword] = useState("");

  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const filteredUsers =
    roleFilter === "ALL" ? users : users.filter((user) => user.role === roleFilter);

  const handleCreateUser = async (event: React.FormEvent) => {
    event.preventDefault();
    setError(null);
    setSuccess(null);

    if (fullName.trim().length < 2) {
      setError("Full name must be at least 2 characters.");
      return;
    }
    if (!email.trim().includes("@")) {
      setError("Please enter a valid email address.");
      return;
    }
    if (password.length < 8 || password.length > 72) {
      setError("Password must be between 8 and 72 characters.");
      return;
    }

    setSubmitting(true);
    try {
      const created = await usersApi.create(authHeader, {
        fullName: fullName.trim(),
        email: email.trim(),
        password,
        role,
      });
      setFullName("");
      setEmail("");
      setPassword("");
      setRole("STUDENT");
      setShowCreateForm(false);
      setSuccess(`Created ${created.role} account for ${created.fullName} (ID #${created.id}).`);
      await onUsersChanged();
    } catch (err) {
      setError(getErrorMessage(err, "Unable to create user."));
    } finally {
      setSubmitting(false);
    }
  };

  const handleResetPassword = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!resetTarget) return;

    setError(null);
    setSuccess(null);

    if (newPassword.length < 8 || newPassword.length > 72) {
      setError("New password must be between 8 and 72 characters.");
      return;
    }

    setSubmitting(true);
    try {
      const res = await usersApi.resetPassword(authHeader, resetTarget.id, {
        password: newPassword,
      });
      setNewPassword("");
      setSuccess(`${res.message} for ${resetTarget.email}.`);
      setResetTarget(null);
    } catch (err) {
      setError(getErrorMessage(err, "Unable to reset password."));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="space-y-6">
      {error && <Alert variant="error" message={error} onClose={() => setError(null)} />}
      {success && <Alert variant="success" message={success} onClose={() => setSuccess(null)} />}

      <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
        <div className="flex flex-wrap items-center gap-2">
          {(["ALL", "ADMIN", "LIBRARIAN", "STUDENT"] as const).map((item) => (
            <button
              key={item}
              type="button"
              onClick={() => setRoleFilter(item)}
              className={`rounded-xl px-3.5 py-1.5 text-xs font-semibold transition ${
                roleFilter === item
                  ? "bg-indigo-600 text-white shadow-sm"
                  : "bg-white text-slate-600 border border-slate-200 hover:bg-slate-50"
              }`}
            >
              {item === "ALL" ? `All (${users.length})` : item}
            </button>
          ))}
        </div>

        <button
          type="button"
          onClick={() => setShowCreateForm((prev) => !prev)}
          className="inline-flex items-center gap-2 self-start rounded-xl bg-indigo-600 px-4 py-2 text-sm font-semibold text-white shadow-sm hover:bg-indigo-700 transition"
        >
          {showCreateForm ? <Plus className="h-4 w-4 rotate-45" /> : <UserPlus className="h-4 w-4" />}
          <span>{showCreateForm ? "Close Form" : "Create User"}</span>
        </button>
      </div>

      {showCreateForm && (
        <form
          onSubmit={handleCreateUser}
          className="rounded-2xl border border-slate-200 bg-white p-6 shadow-sm space-y-4"
        >
          <h3 className="text-base font-semibold text-slate-900">Register New Account</h3>
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
            <div>
              <label htmlFor="user-fullname" className="block text-xs font-semibold text-slate-700">
                Full Name
              </label>
              <input
                id="user-fullname"
                type="text"
                required
                value={fullName}
                onChange={(e) => setFullName(e.target.value)}
                placeholder="Rahul Sharma"
                className="mt-1.5 w-full rounded-xl border border-slate-300 px-3.5 py-2 text-sm focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
              />
            </div>

            <div>
              <label htmlFor="user-email" className="block text-xs font-semibold text-slate-700">
                Email Address
              </label>
              <input
                id="user-email"
                type="email"
                required
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                placeholder="rahul@student.com"
                className="mt-1.5 w-full rounded-xl border border-slate-300 px-3.5 py-2 text-sm focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
              />
            </div>

            <div>
              <label htmlFor="user-password" className="block text-xs font-semibold text-slate-700">
                Password (min 8 chars)
              </label>
              <input
                id="user-password"
                type="password"
                required
                minLength={8}
                maxLength={72}
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                placeholder="Minimum 8 characters"
                className="mt-1.5 w-full rounded-xl border border-slate-300 px-3.5 py-2 text-sm focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
              />
            </div>

            <div>
              <label htmlFor="user-role" className="block text-xs font-semibold text-slate-700">
                Role
              </label>
              <select
                id="user-role"
                value={role}
                onChange={(e) => setRole(e.target.value as UserRole)}
                className="mt-1.5 w-full rounded-xl border border-slate-300 bg-white px-3.5 py-2 text-sm focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
              >
                <option value="STUDENT">STUDENT</option>
                <option value="LIBRARIAN">LIBRARIAN</option>
                <option value="ADMIN">ADMIN</option>
              </select>
            </div>
          </div>

          <div className="flex justify-end gap-3 pt-2">
            <button
              type="button"
              onClick={() => setShowCreateForm(false)}
              className="rounded-xl border border-slate-200 px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={submitting}
              className="rounded-xl bg-indigo-600 px-5 py-2 text-sm font-semibold text-white hover:bg-indigo-700 disabled:opacity-60"
            >
              {submitting ? "Creating..." : "Create Account"}
            </button>
          </div>
        </form>
      )}

      {resetTarget && (
        <form
          onSubmit={handleResetPassword}
          className="rounded-2xl border border-amber-200 bg-amber-50/50 p-5 space-y-4"
        >
          <div className="flex items-center justify-between">
            <h3 className="text-sm font-semibold text-slate-900">
              Reset Password for {resetTarget.fullName} ({resetTarget.email})
            </h3>
            <button
              type="button"
              onClick={() => {
                setResetTarget(null);
                setNewPassword("");
              }}
              className="text-xs font-medium text-slate-500 hover:text-slate-800"
            >
              Cancel
            </button>
          </div>
          <div className="flex flex-col gap-3 sm:flex-row sm:items-end">
            <div className="flex-1">
              <label htmlFor="reset-password" className="block text-xs font-semibold text-slate-700">
                New Password (8–72 characters)
              </label>
              <input
                id="reset-password"
                type="password"
                required
                minLength={8}
                maxLength={72}
                value={newPassword}
                onChange={(e) => setNewPassword(e.target.value)}
                placeholder="Enter new password"
                className="mt-1.5 w-full rounded-xl border border-slate-300 bg-white px-3.5 py-2 text-sm focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
              />
            </div>
            <button
              type="submit"
              disabled={submitting}
              className="rounded-xl bg-slate-900 px-4 py-2 text-sm font-semibold text-white hover:bg-slate-800 disabled:opacity-60"
            >
              {submitting ? "Updating..." : "Update Password"}
            </button>
          </div>
        </form>
      )}

      <div className="overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-sm">
        <div className="overflow-x-auto">
          <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
            <thead className="bg-slate-50 text-xs font-semibold uppercase tracking-wider text-slate-500">
              <tr>
                <th className="px-4 py-3.5">ID</th>
                <th className="px-4 py-3.5">Full Name</th>
                <th className="px-4 py-3.5">Email</th>
                <th className="px-4 py-3.5">Role</th>
                <th className="px-4 py-3.5">Created</th>
                <th className="px-4 py-3.5 text-right">Actions</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {filteredUsers.length === 0 ? (
                <tr>
                  <td colSpan={6} className="px-4 py-8 text-center text-slate-500">
                    No users match the selected filter.
                  </td>
                </tr>
              ) : (
                filteredUsers.map((user) => (
                  <tr key={user.id} className="hover:bg-slate-50/70">
                    <td className="px-4 py-3 font-mono text-xs text-slate-500">#{user.id}</td>
                    <td className="px-4 py-3 font-medium text-slate-900">{user.fullName}</td>
                    <td className="px-4 py-3 text-slate-600">{user.email}</td>
                    <td className="px-4 py-3">
                      <Badge variant={ROLE_BADGE[user.role]}>{user.role}</Badge>
                    </td>
                    <td className="px-4 py-3 text-xs text-slate-500">{formatDate(user.createdAt)}</td>
                    <td className="px-4 py-3 text-right">
                      <button
                        type="button"
                        onClick={() => {
                          setResetTarget(user);
                          setNewPassword("");
                          setError(null);
                        }}
                        className="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 px-2.5 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-100"
                      >
                        <KeyRound className="h-3.5 w-3.5" />
                        <span>Reset Password</span>
                      </button>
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
