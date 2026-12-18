import mongoose, { Schema, type InferSchemaType } from 'mongoose';

/**
 * A pending "forgot password" code. Only a hash of the 6-digit code is stored.
 * One per user at a time; MongoDB deletes it once expired.
 */
const passwordResetSchema = new Schema(
  {
    userId: { type: Schema.Types.ObjectId, ref: 'User', required: true, unique: true },
    codeHash: { type: String, required: true },
    attempts: { type: Number, default: 0 },
    expiresAt: { type: Date, required: true },
  },
  { timestamps: true }
);

passwordResetSchema.index({ expiresAt: 1 }, { expireAfterSeconds: 0 });

export type PasswordResetDoc = InferSchemaType<typeof passwordResetSchema> & {
  _id: mongoose.Types.ObjectId;
};
export const PasswordReset = mongoose.model('PasswordReset', passwordResetSchema);
