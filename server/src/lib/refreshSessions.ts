import crypto from 'crypto';
import { RefreshSession } from '../models/RefreshSession.js';

/** A refresh token is valid for 7 days after it was issued. Every refresh issues a new one. */
export const REFRESH_TOKEN_TTL_SECONDS = 7 * 24 * 60 * 60;

/**
 * If a refresh response is lost on the network, the app retries with the token it
 * still has. Accept that previous token for this long instead of signing the user out.
 */
const REUSE_GRACE_MS = 2 * 60 * 1000;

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
 * Swaps a valid refresh token for a new one.
 * Returns null when the token is unknown, expired or was already used (outside
 * the grace period). Reusing an old token ends that session: it may have been stolen.
 */
export async function rotateRefreshToken(
  presented: string,
): Promise<(IssuedRefreshToken & { userId: string }) | null> {
  const presentedHash = hash(presented);
  const now = new Date();
  const refreshToken = newToken();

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
  if (current) {
    return {
      userId: current.userId.toString(),
      refreshToken,
      refreshTokenExpiresIn: REFRESH_TOKEN_TTL_SECONDS,
    };
  }

  const previous = await RefreshSession.findOne({ previousTokenHash: presentedHash });
  if (!previous) return null;

  const withinGrace =
    previous.rotatedAt != null &&
    now.getTime() - previous.rotatedAt.getTime() <= REUSE_GRACE_MS &&
    previous.expiresAt > now;
  if (!withinGrace) {
    await RefreshSession.deleteOne({ _id: previous._id });
    return null;
  }

  // The app never received the last token: issue another. Whoever holds the
  // newest token wins; the replaced one stops working.
  await RefreshSession.updateOne(
    { _id: previous._id },
    { $set: { tokenHash: hash(refreshToken), expiresAt: expiry() } },
  );
  return {
    userId: previous.userId.toString(),
    refreshToken,
    refreshTokenExpiresIn: REFRESH_TOKEN_TTL_SECONDS,
  };
}

export async function revokeRefreshToken(presented: string): Promise<void> {
  const presentedHash = hash(presented);
  await RefreshSession.deleteOne({
    $or: [{ tokenHash: presentedHash }, { previousTokenHash: presentedHash }],
  });
}
