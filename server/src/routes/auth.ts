import { Router, type Request } from 'express';
import bcrypt from 'bcryptjs';
import { z } from 'zod';
import { User } from '../models/User.js';
import { Category } from '../models/Category.js';
import {
  ACCESS_TOKEN_TTL_SECONDS,
  COOKIE_NAME,
  cookieOptions,
  signAccessToken,
  signToken,
} from '../lib/jwt.js';
import {
  createRefreshSession,
  revokeRefreshToken,
  rotateRefreshToken,
} from '../lib/refreshSessions.js';
import { requireAuth } from '../middleware/auth.js';
import { stripUserId } from '../middleware/stripUserId.js';

const router = Router();

/** Native clients ask for tokens in the body (they can't use the httpOnly cookie). */
function wantsToken(req: Request): boolean {
  return req.get('X-Auth-Mode') === 'token';
}

/**
 * Native apps: a 15-minute access token plus a 7-day refresh token. The browser
 * keeps using the httpOnly cookie instead.
 */
async function issueTokens(req: Request, user: { _id: unknown; email: string }) {
  const userId = String(user._id);
  const session = await createRefreshSession(userId, req.get('User-Agent'));
  return {
    accessToken: signAccessToken({ sub: userId, email: user.email }),
    accessTokenExpiresIn: ACCESS_TOKEN_TTL_SECONDS,
    ...session,
  };
}

function publicUser(user: {
  _id: unknown;
  email: string;
  name: string;
  settings?: unknown;
}) {
  return { _id: user._id, email: user.email, name: user.name, settings: user.settings };
}

const authSchema = z.object({
  email: z.string().email(),
  password: z.string().min(8),
  name: z.string().min(1).optional(),
});

const DEFAULT_CATEGORIES = [
  { name: 'Salary', type: 'income' as const },
  { name: 'Food', type: 'expense' as const },
  { name: 'Transport', type: 'expense' as const },
  { name: 'Rent', type: 'expense' as const },
  { name: 'Utilities', type: 'expense' as const },
  { name: 'Shopping', type: 'expense' as const },
  { name: 'Health', type: 'expense' as const },
  { name: 'Entertainment', type: 'expense' as const },
];

async function seedCategories(userId: string) {
  await Category.insertMany(
    DEFAULT_CATEGORIES.map((c) => ({ ...c, userId }))
  );
}

router.post('/signup', stripUserId, async (req, res) => {
  const parsed = authSchema.safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: parsed.error.flatten() });
    return;
  }

  const { email, password, name } = parsed.data;
  const existing = await User.findOne({ email });
  if (existing) {
    res.status(409).json({ error: 'Email already registered' });
    return;
  }

  const passwordHash = await bcrypt.hash(password, 12);
  const user = await User.create({
    email,
    name: name ?? email.split('@')[0],
    passwordHash,
  });

  await seedCategories(user._id.toString());

  if (wantsToken(req)) {
    res.status(201).json({ ...publicUser(user), ...(await issueTokens(req, user)) });
    return;
  }
  const token = signToken({ sub: user._id.toString(), email: user.email });
  res.cookie(COOKIE_NAME, token, cookieOptions());
  res.status(201).json(publicUser(user));
});

router.post('/login', stripUserId, async (req, res) => {
  const parsed = authSchema.omit({ name: true }).safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: parsed.error.flatten() });
    return;
  }

  const { email, password } = parsed.data;
  const user = await User.findOne({ email });
  if (!user) {
    res.status(401).json({ error: 'Invalid credentials' });
    return;
  }

  const valid = await bcrypt.compare(password, user.passwordHash);
  if (!valid) {
    res.status(401).json({ error: 'Invalid credentials' });
    return;
  }

  if (wantsToken(req)) {
    res.json({ ...publicUser(user), ...(await issueTokens(req, user)) });
    return;
  }
  const token = signToken({ sub: user._id.toString(), email: user.email });
  res.cookie(COOKIE_NAME, token, cookieOptions());
  res.json(publicUser(user));
});

const refreshSchema = z.object({ refreshToken: z.string().min(20).max(200) });

/** Native apps: swap a refresh token for a new access + refresh token pair. */
router.post('/refresh', stripUserId, async (req, res) => {
  const parsed = refreshSchema.safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: parsed.error.flatten() });
    return;
  }

  const rotated = await rotateRefreshToken(parsed.data.refreshToken);
  const user = rotated ? await User.findById(rotated.userId).select('email') : null;
  if (!rotated || !user) {
    res.status(401).json({ error: 'Session expired. Please sign in again.' });
    return;
  }

  res.json({
    accessToken: signAccessToken({ sub: rotated.userId, email: user.email }),
    accessTokenExpiresIn: ACCESS_TOKEN_TTL_SECONDS,
    refreshToken: rotated.refreshToken,
    refreshTokenExpiresIn: rotated.refreshTokenExpiresIn,
  });
});

router.post('/logout', async (req, res) => {
  // Native apps send their refresh token so this device's session ends on the server too.
  const refreshToken = refreshSchema.safeParse(req.body ?? {});
  if (refreshToken.success) await revokeRefreshToken(refreshToken.data.refreshToken);
  res.clearCookie(COOKIE_NAME, { path: '/' });
  res.json({ ok: true });
});

router.get('/me', requireAuth, async (req, res) => {
  const user = await User.findById(req.userId).select('-passwordHash');
  if (!user) {
    res.status(404).json({ error: 'User not found' });
    return;
  }
  res.json(user);
});

export default router;
