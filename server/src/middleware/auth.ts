import type { Request, Response, NextFunction } from 'express';
import { COOKIE_NAME, cookieOptions, signToken, verifyToken } from '../lib/jwt.js';

/** Browser cookies older than this are renewed, so regular use never hits the 7-day expiry. */
const COOKIE_RENEW_AFTER_SECONDS = 24 * 60 * 60;

declare global {
  namespace Express {
    interface Request {
      userId: string;
      userEmail: string;
    }
  }
}

export function requireAuth(req: Request, res: Response, next: NextFunction) {
  // Browser uses the httpOnly cookie; native apps send a bearer token
  const header = req.headers.authorization;
  const bearer = header?.startsWith('Bearer ') ? header.slice(7).trim() : undefined;
  const cookie = req.cookies[COOKIE_NAME] as string | undefined;
  const token = cookie ?? bearer;
  if (!token) {
    res.status(401).json({ error: 'Unauthorized' });
    return;
  }

  try {
    const payload = verifyToken(token);
    req.userId = payload.sub;
    req.userEmail = payload.email;
    // Sliding web session: a cookie used today gets a fresh 7 days.
    if (cookie && payload.iat && Date.now() / 1000 - payload.iat > COOKIE_RENEW_AFTER_SECONDS) {
      res.cookie(COOKIE_NAME, signToken({ sub: payload.sub, email: payload.email }), cookieOptions());
    }
    next();
  } catch {
    res.status(401).json({ error: 'Invalid token' });
  }
}
