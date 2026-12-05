import test from "node:test";
import assert from "node:assert/strict";
import {
  getDashboardPathForRole,
  getPostAuthPath,
  normalizeLoginIdentifier,
  validateLoginInput,
  validatePasswordChangeInput,
} from "../src/lib/auth-helpers";
import { authApi, createBasicAuthHeader } from "../src/lib/api-client";

test("normalizeLoginIdentifier lowercases emails and uppercases USNs", () => {
  assert.equal(normalizeLoginIdentifier("  Admin@Library.Org  "), "admin@library.org");
  assert.equal(normalizeLoginIdentifier("  4gh00cs002 "), "4GH00CS002");
  assert.equal(normalizeLoginIdentifier("   "), "");
});

test("validateLoginInput accepts student USN, provisional USN, and email", () => {
  const usnResult = validateLoginInput("  4gh00cs001 ", "SyntheticTestPass#2026");
  assert.deepEqual(usnResult, {
    ok: true,
    identifier: "4GH00CS001",
    parsedStudentId: undefined,
  });

  const emailResult = validateLoginInput("  Rahul@Student.COM ", "Secret#123", "42");
  assert.deepEqual(emailResult, {
    ok: true,
    identifier: "rahul@student.com",
    parsedStudentId: 42,
  });

  const invalidEmailResult = validateLoginInput("bad@", "Secret#123");
  assert.equal(invalidEmailResult.ok, false);

  const blankResult = validateLoginInput("   ", "Secret#123");
  assert.equal(blankResult.ok, false);
});

test("validatePasswordChangeInput enforces confirmation and rejects temporary password reuse", () => {
  assert.equal(
    validatePasswordChangeInput("", "NewPassword#2026", "NewPassword#2026"),
    "Please enter your current password."
  );
  assert.equal(
    validatePasswordChangeInput("SyntheticTestPass#2026", "short", "short"),
    "New password must be between 8 and 72 characters."
  );
  assert.equal(
    validatePasswordChangeInput("SyntheticTestPass#2026", "NewPassword#2026", "Different#2026"),
    "New password and confirmation do not match."
  );
  assert.equal(
    validatePasswordChangeInput("SyntheticTestPass#2026", "SyntheticTestPass#2026", "SyntheticTestPass#2026"),
    "New password must be different from your current password."
  );
  assert.equal(
    validatePasswordChangeInput("SyntheticTestPass#2026", "NewPassword#2026", "NewPassword#2026"),
    null
  );
});

test("getPostAuthPath forces /change-password when mustChangePassword is true", () => {
  assert.equal(
    getPostAuthPath({ role: "STUDENT", mustChangePassword: true }),
    "/change-password"
  );
  assert.equal(
    getPostAuthPath({ role: "ADMIN", mustChangePassword: true }),
    "/change-password"
  );
  assert.equal(
    getPostAuthPath({ role: "STUDENT", mustChangePassword: false }),
    "/student"
  );
  assert.equal(getDashboardPathForRole("LIBRARIAN"), "/librarian");
});

test("createBasicAuthHeader and authApi send Basic Auth and hit /api/auth endpoints", async () => {
  const originalFetch = globalThis.fetch;
  const calls: Array<{ url: string; method: string; authHeader: string | null }> = [];

  globalThis.fetch = (async (input: string | URL | Request, init?: RequestInit) => {
    const headers = new Headers(init?.headers);
    calls.push({
      url: String(input),
      method: init?.method ?? "GET",
      authHeader: headers.get("Authorization"),
    });

    return new Response(
      JSON.stringify({
        id: 10,
        fullName: "Test Student Two",
        email: "student2@example.com",
        usn: "4GH00CS002",
        usnProvisional: false,
        role: "STUDENT",
        mustChangePassword: calls.length === 1,
      }),
      { status: 200, headers: { "Content-Type": "application/json" } }
    );
  }) as typeof fetch;

  try {
    const authHeader = createBasicAuthHeader("4GH00CS002", "SyntheticTestPass#2026");
    assert.equal(
      authHeader,
      `Basic ${Buffer.from("4GH00CS002:SyntheticTestPass#2026", "utf8").toString("base64")}`
    );

    const profile = await authApi.me(authHeader);
    assert.equal(profile.mustChangePassword, true);
    assert.equal(profile.usn, "4GH00CS002");

    const updated = await authApi.changePassword(authHeader, {
      currentPassword: "SyntheticTestPass#2026",
      newPassword: "PersonalPass#2026",
      confirmPassword: "PersonalPass#2026",
    });
    assert.equal(updated.mustChangePassword, false);

    assert.equal(calls.length, 2);
    assert.ok(calls[0].url.endsWith("/api/auth/me"));
    assert.equal(calls[0].method, "GET");
    assert.equal(calls[0].authHeader, authHeader);
    assert.ok(calls[1].url.endsWith("/api/auth/change-password"));
    assert.equal(calls[1].method, "POST");
  } finally {
    globalThis.fetch = originalFetch;
  }
});
