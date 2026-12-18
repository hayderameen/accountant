import nodemailer, { type Transporter } from 'nodemailer';
import type SMTPTransport from 'nodemailer/lib/smtp-transport/index.js';

/**
 * Outgoing mail. Two ways to set it up, both through environment variables:
 *
 * 1. Gmail (simplest, free, no domain needed): GMAIL_USER is the Gmail address,
 *    GMAIL_APP_PASSWORD is an app password from
 *    https://myaccount.google.com/apppasswords (needs 2-Step Verification on).
 *
 * 2. Any other SMTP provider: SMTP_HOST, SMTP_PORT, SMTP_USER, SMTP_PASS.
 *    SMTP_SECURE=true forces TLS from the start (port 465 does by default).
 *
 * MAIL_FROM optionally sets the sender, e.g. "Accountant <you@gmail.com>".
 */
export class MailNotConfiguredError extends Error {
  constructor() {
    super('Email is not set up on the server');
  }
}

/** The transport options for whichever setup is present, or null for none. */
export function mailTransportOptions(env = process.env): SMTPTransport.Options | null {
  if (env.GMAIL_USER && env.GMAIL_APP_PASSWORD) {
    return {
      service: 'gmail',
      // Google shows app passwords in groups of four ("abcd efgh ..."); spaces aren't part of it.
      auth: { user: env.GMAIL_USER.trim(), pass: env.GMAIL_APP_PASSWORD.replace(/\s+/g, '') },
    };
  }
  if (env.SMTP_HOST && env.SMTP_USER && env.SMTP_PASS) {
    const port = Number(env.SMTP_PORT ?? 587);
    return {
      host: env.SMTP_HOST,
      port,
      secure: env.SMTP_SECURE ? env.SMTP_SECURE === 'true' : port === 465,
      auth: { user: env.SMTP_USER, pass: env.SMTP_PASS },
    };
  }
  return null;
}

function sender(env = process.env): string | undefined {
  if (env.MAIL_FROM) return env.MAIL_FROM;
  const address = env.GMAIL_USER?.trim() || env.SMTP_USER;
  return address ? `Accountant <${address}>` : undefined;
}

/** Can mail be delivered? (Development without a mail setup prints it instead.) */
export function mailConfigured(): boolean {
  return mailTransportOptions() !== null || process.env.NODE_ENV !== 'production';
}

let transporter: Transporter | null = null;

export async function sendMail(to: string, subject: string, text: string, html?: string): Promise<void> {
  const options = mailTransportOptions();
  if (!options) {
    // Local development without a mail setup: print instead of sending. Never in
    // production, where it would put reset codes in the logs.
    if (process.env.NODE_ENV !== 'production') {
      console.log(`[mail to ${to}] ${subject}\n${text}`);
      return;
    }
    throw new MailNotConfiguredError();
  }
  transporter ??= nodemailer.createTransport(options);
  await transporter.sendMail({ from: sender(), to, subject, text, html });
}
