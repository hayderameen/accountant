import { Router, type Request, type Response } from 'express';
import bcrypt from 'bcryptjs';
import crypto from 'crypto';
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
import { PasswordReset } from '../models/PasswordReset.js';
import { RefreshSession } from '../models/RefreshSession.js';
import { mailConfigured, sendMail } from '../lib/mailer.js';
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

// ── Passwords ─────────────────────────────────────────────────────────

const RESET_CODE_TTL_MS = 10 * 60 * 1000;
const RESET_RESEND_MS = 60 * 1000;
const RESET_MAX_ATTEMPTS = 5;

const passwordSchema = z.string().min(8, 'Password must be at least 8 characters');

function normalizeEmail(email: string): string {
  return email.trim().toLowerCase();
}

/** Keyed hash: a leaked database row doesn't reveal or let anyone brute-force the code offline. */
function hashResetCode(userId: string, code: string): string {
  return crypto.createHmac('sha256', process.env.JWT_SECRET!).update(`${userId}:${code}`).digest('hex');
}

function firstIssue(error: z.ZodError): string {
  return error.issues[0]?.message ?? 'Invalid request';
}

/**
 * After a password change or reset: end every app session (other phones must
 * sign in again) and sign this client in with the new password.
 */
async function startFreshSession(req: Request, res: Response, user: { _id: unknown; email: string; name: string; settings?: unknown }) {
  await RefreshSession.deleteMany({ userId: user._id });
  if (wantsToken(req)) {
    return { ...publicUser(user), ...(await issueTokens(req, user)) };
  }
  res.cookie(COOKIE_NAME, signToken({ sub: String(user._id), email: user.email }), cookieOptions());
  return publicUser(user);
}

/**
 * POST /auth/forgot-password {email} – emails a 6-digit code, valid 10 minutes.
 * Always answers the same way, so it can't be used to find out who has an account.
 */
router.post('/forgot-password', stripUserId, async (req, res) => {
  const parsed = z.object({ email: z.string().email('Enter a valid email') }).safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: firstIssue(parsed.error) });
    return;
  }
  if (!mailConfigured()) {
    res.status(503).json({ error: "Password reset by email isn't available right now" });
    return;
  }

  const done = () => res.json({ ok: true });
  const user = await User.findOne({ email: normalizeEmail(parsed.data.email) });
  if (!user) return done();

  const userId = user._id.toString();
  const existing = await PasswordReset.findOne({ userId });
  // One email a minute at most; the code already sent stays valid.
  if (existing?.updatedAt && Date.now() - existing.updatedAt.getTime() < RESET_RESEND_MS) return done();

  const code = crypto.randomInt(0, 1_000_000).toString().padStart(6, '0');
  await PasswordReset.findOneAndUpdate(
    { userId },
    { $set: { codeHash: hashResetCode(userId, code), attempts: 0, expiresAt: new Date(Date.now() + RESET_CODE_TTL_MS) } },
    { upsert: true },
  );

  try {
    await sendMail(
      user.email,
      `${code} is your Accountant reset code`,
      `Your code to reset your Accountant password is ${code}.\n\nIt expires in 10 minutes. If you didn't ask for this, you can ignore this email; your password hasn't changed.`,
      `<p>Your code to reset your Accountant password is:</p>
<p style="font-size:28px;font-weight:700;letter-spacing:6px">${code}</p>
<p>It expires in 10 minutes. If you didn't ask for this, you can ignore this email; your password hasn't changed.</p>`,
    );
  } catch (err) {
    console.error('Password reset email failed', err);
    await PasswordReset.deleteOne({ userId });
  }
  done();
});

/** POST /auth/reset-password {email, code, password} – sets the new password and signs in. */
router.post('/reset-password', stripUserId, async (req, res) => {
  const parsed = z
    .object({
      email: z.string().email('Enter a valid email'),
      code: z.string().trim().regex(/^\d{6}$/, 'Enter the 6-digit code from the email'),
      password: passwordSchema,
    })
    .safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: firstIssue(parsed.error) });
    return;
  }

  const invalid = () => res.status(400).json({ error: 'That code is wrong or has expired' });
  const user = await User.findOne({ email: normalizeEmail(parsed.data.email) });
  if (!user) return invalid();
  const userId = user._id.toString();
  const reset = await PasswordReset.findOne({ userId });
  if (!reset || reset.expiresAt.getTime() < Date.now()) return invalid();

  if (reset.attempts >= RESET_MAX_ATTEMPTS) {
    await PasswordReset.deleteOne({ _id: reset._id });
    res.status(400).json({ error: 'Too many wrong codes. Ask for a new one.' });
    return;
  }

  const expected = Buffer.from(reset.codeHash, 'hex');
  const given = Buffer.from(hashResetCode(userId, parsed.data.code), 'hex');
  if (expected.length !== given.length || !crypto.timingSafeEqual(expected, given)) {
    await PasswordReset.updateOne({ _id: reset._id }, { $inc: { attempts: 1 } });
    return invalid();
  }

  user.passwordHash = await bcrypt.hash(parsed.data.password, 12);
  await user.save();
  await PasswordReset.deleteOne({ _id: reset._id });
  res.json(await startFreshSession(req, res, user));
});

/** POST /auth/change-password {currentPassword, newPassword} – signed in; ends other sessions. */
router.post('/change-password', requireAuth, stripUserId, async (req, res) => {
  const parsed = z
    .object({ currentPassword: z.string().min(1, 'Enter your current password'), newPassword: passwordSchema })
    .safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: firstIssue(parsed.error) });
    return;
  }

  const user = await User.findById(req.userId);
  if (!user) {
    res.status(404).json({ error: 'User not found' });
    return;
  }
  if (!(await bcrypt.compare(parsed.data.currentPassword, user.passwordHash))) {
    res.status(400).json({ error: 'Current password is incorrect' });
    return;
  }
  if (await bcrypt.compare(parsed.data.newPassword, user.passwordHash)) {
    res.status(400).json({ error: 'The new password must be different' });
    return;
  }

  user.passwordHash = await bcrypt.hash(parsed.data.newPassword, 12);
  await user.save();
  await PasswordReset.deleteOne({ userId: user._id });
  res.json(await startFreshSession(req, res, user));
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
