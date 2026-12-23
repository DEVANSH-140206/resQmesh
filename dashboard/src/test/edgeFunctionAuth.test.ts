import { describe, it, expect } from "vitest";

/**
 * Verification contract implemented by backend/supabase/functions/upload-incident/index.ts
 */
interface AuthUser {
  id: string;
  app_metadata?: Record<string, unknown>;
  user_metadata?: Record<string, unknown>;
}

interface AuthVerificationResult {
  statusCode: number;
  error?: string;
  user?: AuthUser;
}

function evaluateEdgeFunctionGatewayAuth(params: {
  authHeader: string | null;
  supabaseAnonKey: string;
  mockVerifyToken: (token: string) => { user: AuthUser | null; error: string | null };
}): AuthVerificationResult {
  const { authHeader, supabaseAnonKey, mockVerifyToken } = params;

  if (!authHeader || !authHeader.startsWith("Bearer ")) {
    return {
      statusCode: 401,
      error: "Unauthorized: Missing or malformed Authorization header. Bearer token required.",
    };
  }

  const token = authHeader.replace(/^Bearer\s+/i, "").trim();
  if (!token) {
    return {
      statusCode: 401,
      error: "Unauthorized: Empty bearer token provided.",
    };
  }

  if (supabaseAnonKey && token === supabaseAnonKey) {
    return {
      statusCode: 403,
      error: "Forbidden: Public anon key cannot be used as gateway authorization.",
    };
  }

  const { user, error } = mockVerifyToken(token);
  if (error || !user) {
    return {
      statusCode: 401,
      error: `Unauthorized: Invalid or expired Supabase access token: ${error ?? "User not found"}`,
    };
  }

  // Strictly require app_metadata.role === 'gateway'
  // Reject any self-assigned role in user_metadata
  const assignedRole = user.app_metadata?.role;
  if (assignedRole !== "gateway") {
    return {
      statusCode: 403,
      error: `Forbidden: Gateway role required in app_metadata. Current role: ${assignedRole ?? "none"}`,
    };
  }

  return { statusCode: 200, user };
}

describe("Prompt 7B: Supabase Edge Function Gateway Security Specification", () => {
  const mockAnonKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.anon-publishable-key-demo";

  it("1. Missing authorization: rejects request with HTTP 401", () => {
    const result = evaluateEdgeFunctionGatewayAuth({
      authHeader: null,
      supabaseAnonKey: mockAnonKey,
      mockVerifyToken: () => ({ user: null, error: null }),
    });

    expect(result.statusCode).toBe(401);
    expect(result.error).toContain("Missing or malformed Authorization header");
  });

  it("2. Malformed token: rejects non-Bearer header or empty token with HTTP 401", () => {
    const nonBearerResult = evaluateEdgeFunctionGatewayAuth({
      authHeader: "Basic dXNlcjpwYXNz",
      supabaseAnonKey: mockAnonKey,
      mockVerifyToken: () => ({ user: null, error: null }),
    });
    expect(nonBearerResult.statusCode).toBe(401);

    const emptyBearerResult = evaluateEdgeFunctionGatewayAuth({
      authHeader: "Bearer    ",
      supabaseAnonKey: mockAnonKey,
      mockVerifyToken: () => ({ user: null, error: null }),
    });
    expect(emptyBearerResult.statusCode).toBe(401);
    expect(emptyBearerResult.error).toContain("Empty bearer token");
  });

  it("3. Expired or invalid tokens: rejects with HTTP 401", () => {
    const expiredResult = evaluateEdgeFunctionGatewayAuth({
      authHeader: "Bearer expired-token-123",
      supabaseAnonKey: mockAnonKey,
      mockVerifyToken: () => ({ user: null, error: "JWT expired" }),
    });
    expect(expiredResult.statusCode).toBe(401);
    expect(expiredResult.error).toContain("JWT expired");

    const invalidSigResult = evaluateEdgeFunctionGatewayAuth({
      authHeader: "Bearer tampered-jwt-token",
      supabaseAnonKey: mockAnonKey,
      mockVerifyToken: () => ({ user: null, error: "Invalid signature" }),
    });
    expect(invalidSigResult.statusCode).toBe(401);
    expect(invalidSigResult.error).toContain("Invalid signature");
  });

  it("4. Public anon key: explicitly rejected with HTTP 403 Forbidden", () => {
    const anonResult = evaluateEdgeFunctionGatewayAuth({
      authHeader: `Bearer ${mockAnonKey}`,
      supabaseAnonKey: mockAnonKey,
      mockVerifyToken: () => ({
        user: { id: "anon-user", app_metadata: { role: "anon" } },
        error: null,
      }),
    });
    expect(anonResult.statusCode).toBe(403);
    expect(anonResult.error).toContain("Public anon key cannot be used as gateway authorization");
  });

  it("5. Valid user token without gateway role: rejected with HTTP 403 Forbidden", () => {
    const unprivilegedResult = evaluateEdgeFunctionGatewayAuth({
      authHeader: "Bearer valid-authenticated-user-token",
      supabaseAnonKey: mockAnonKey,
      mockVerifyToken: () => ({
        user: { id: "user-123", app_metadata: { role: "authenticated" } },
        error: null,
      }),
    });
    expect(unprivilegedResult.statusCode).toBe(403);
    expect(unprivilegedResult.error).toContain("Gateway role required in app_metadata");
  });

  it("6. Valid dispatcher token attempting gateway upload: rejected with HTTP 403 Forbidden", () => {
    const dispatcherResult = evaluateEdgeFunctionGatewayAuth({
      authHeader: "Bearer valid-dispatcher-token",
      supabaseAnonKey: mockAnonKey,
      mockVerifyToken: () => ({
        user: { id: "dispatcher-456", app_metadata: { role: "dispatcher" } },
        error: null,
      }),
    });
    expect(dispatcherResult.statusCode).toBe(403);
    expect(dispatcherResult.error).toContain("Gateway role required in app_metadata");
  });

  it("7. Role spoofing in user_metadata: rejected with HTTP 403 Forbidden", () => {
    const spoofResult = evaluateEdgeFunctionGatewayAuth({
      authHeader: "Bearer spoof-attempt-token",
      supabaseAnonKey: mockAnonKey,
      mockVerifyToken: () => ({
        user: {
          id: "attacker-789",
          app_metadata: { role: "user" },
          user_metadata: { role: "gateway" }, // Attacker trying to elevate role
        },
        error: null,
      }),
    });
    expect(spoofResult.statusCode).toBe(403);
    expect(spoofResult.error).toContain("Gateway role required in app_metadata");
  });

  it("8. Valid gateway token: accepted with HTTP 200 OK", () => {
    const successResult = evaluateEdgeFunctionGatewayAuth({
      authHeader: "Bearer valid-gateway-access-token",
      supabaseAnonKey: mockAnonKey,
      mockVerifyToken: () => ({
        user: { id: "gateway-node-01", app_metadata: { role: "gateway" } },
        error: null,
      }),
    });
    expect(successResult.statusCode).toBe(200);
    expect(successResult.user?.id).toBe("gateway-node-01");
  });
});
