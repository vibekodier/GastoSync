import { createHash, timingSafeEqual } from "node:crypto";
import type { RequestHandler } from "express";

function sha256(value: string): Buffer {
  return createHash("sha256").update(value, "utf8").digest();
}

/**
 * Constant-time x-api-key authentication middleware.
 * Hashing both sides with SHA-256 ensures equal-length buffers for timingSafeEqual.
 */
export function createApiKeyAuth(expectedApiKey: string): RequestHandler {
  const normalizedExpected = expectedApiKey.trim();
  if (!normalizedExpected) {
    throw new Error("API_KEY must be a non-empty string");
  }

  const expectedDigest = sha256(normalizedExpected);

  return (req, res, next) => {
    const provided = req.headers["x-api-key"];
    if (typeof provided !== "string" || !provided) {
      res.status(401).json({ error: "Unauthorized" });
      return;
    }

    const providedDigest = sha256(provided);
    if (!timingSafeEqual(expectedDigest, providedDigest)) {
      res.status(401).json({ error: "Unauthorized" });
      return;
    }

    next();
  };
}
