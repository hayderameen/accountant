import { z } from 'zod';

/**
 * Offline clients generate ObjectIds locally so later queued changes can
 * reference records before they reach the server. Creates that carry an id
 * are idempotent: replaying the same request returns the existing record.
 */
export const clientIdSchema = z
  .string()
  .regex(/^[a-f0-9]{24}$/i, 'Invalid id')
  .optional();

export function withClientId<T extends Record<string, unknown>>(
  data: T,
  id: string | undefined,
): T & { _id?: string } {
  return id ? { ...data, _id: id } : data;
}
