import crypto from 'crypto';
import { RefreshSession } from '../models/RefreshSession.js';

/** A refresh token is valid for 7 days after it was issued. Every refresh issues a new one. */
export const REFRESH_TOKEN_TTL_SECONDS = 7 * 24 * 60 * 60;

export interface IssuedRefreshToken {
  refreshToken: string;
  refreshTokenExpiresIn: number;
}

function newToken(): string {
  return crypto.randomBytes(32).toString('base64url');
}

function hash(token: string): string {
  return crypto.createHash('sha256').update(token).digest('hex');
}

function expiry(): Date {
  return new Date(Date.now() + REFRESH_TOKEN_TTL_SECONDS * 1000);
}

export async function createRefreshSession(
  userId: string,
  userAgent?: string,
): Promise<IssuedRefreshToken> {
  const refreshToken = newToken();
  await RefreshSession.create({
    userId,
    tokenHash: hash(refreshToken),
    expiresAt: expiry(),
    userAgent: userAgent?.slice(0, 200),
  });
  return { refreshToken, refreshTokenExpiresIn: REFRESH_TOKEN_TTL_SECONDS };
}

/**
 * Swaps a valid refresh token for a new one. Returns null when the token is
 * unknown or the session has expired.
 *
 * The token just replaced keeps working until the new one is used. A phone
 * whose refresh response was lost (slow cold start, flaky network, app killed
 * mid-request) still holds the old token, and may only retry much later.
 * Rejecting it would sign the user out for nothing. Once the phone uses the
 * new token, the old one stops working for good.
 */
export async function rotateRefreshToken(
  presented: string,
): Promise<(IssuedRefreshToken & { userId: string }) | null> {
  const presentedHash = hash(presented);
  const now = new Date();
  const refreshToken = newToken();
  const issued = (userId: unknown) => ({
    userId: String(userId),
    refreshToken,
    refreshTokenExpiresIn: REFRESH_TOKEN_TTL_SECONDS,
  });

  // The current token: rotate. The presented one becomes "previous".
  const current = await RefreshSession.findOneAndUpdate(
    { tokenHash: presentedHash, expiresAt: { $gt: now } },
    {
      $set: {
        tokenHash: hash(refreshToken),
        previousTokenHash: presentedHash,
        rotatedAt: now,
        expiresAt: expiry(),
      },
    },
    { new: true },
  );
  if (current) return issued(current.userId);

  // The previous token: the phone never got (or never saved) the last one.
  // Issue a fresh token in place of that undelivered one.
  const previous = await RefreshSession.findOneAndUpdate(
    { previousTokenHash: presentedHash, expiresAt: { $gt: now } },
    { $set: { tokenHash: hash(refreshToken), rotatedAt: now, expiresAt: expiry() } },
    { new: true },
  );
  if (previous) return issued(previous.userId);

  return null;
}

export async function revokeRefreshToken(presented: string): Promise<void> {
  const presentedHash = hash(presented);
  await RefreshSession.deleteOne({
    $or: [{ tokenHash: presentedHash }, { previousTokenHash: presentedHash }],
  });
}
