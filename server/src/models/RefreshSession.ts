import mongoose, { Schema, type InferSchemaType } from 'mongoose';

/**
 * One signed-in native device. The refresh token itself is never stored, only
 * its SHA-256 hash. Each refresh rotates the token in place, so a device keeps
 * exactly one document however often it refreshes.
 */
const refreshSessionSchema = new Schema(
  {
    userId: { type: Schema.Types.ObjectId, ref: 'User', required: true, index: true },
    tokenHash: { type: String, required: true, unique: true },
    /** The token this one replaced: still accepted until the current one is used (lost responses). */
    previousTokenHash: { type: String, index: true, sparse: true },
    rotatedAt: { type: Date },
    /** Sliding: pushed forward on every refresh. MongoDB deletes the document once passed. */
    expiresAt: { type: Date, required: true },
    userAgent: { type: String },
  },
  { timestamps: true }
);

refreshSessionSchema.index({ expiresAt: 1 }, { expireAfterSeconds: 0 });

export type RefreshSessionDoc = InferSchemaType<typeof refreshSessionSchema> & {
  _id: mongoose.Types.ObjectId;
};
export const RefreshSession = mongoose.model('RefreshSession', refreshSessionSchema);
