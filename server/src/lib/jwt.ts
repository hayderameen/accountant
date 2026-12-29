import jwt from 'jsonwebtoken';

const COOKIE_NAME = 'access_token';
const EXPIRES_IN = '7d';

export interface JwtPayload {
  sub: string;
  email: string;
  /** Issued-at, seconds (set by jsonwebtoken when signing). */
  iat?: number;
}

/** Native apps get short-lived access tokens and renew them with a refresh token. */
export const ACCESS_TOKEN_TTL_SECONDS = 15 * 60;

export function signToken(payload: JwtPayload): string {
  return jwt.sign(payload, process.env.JWT_SECRET!, { expiresIn: EXPIRES_IN });
}

export function signAccessToken(payload: JwtPayload): string {
  return jwt.sign(payload, process.env.JWT_SECRET!, {
    expiresIn: ACCESS_TOKEN_TTL_SECONDS,
  });
}

export function verifyToken(token: string): JwtPayload {
  return jwt.verify(token, process.env.JWT_SECRET!) as JwtPayload;
}

export { COOKIE_NAME };

export function cookieOptions() {
  const isProd = process.env.NODE_ENV === 'production';
  return {
    httpOnly: true,
    secure: isProd,
    sameSite: 'strict' as const,
    path: '/',
    maxAge: 7 * 24 * 60 * 60 * 1000,
  };
}
