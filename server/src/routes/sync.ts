import { Router } from "express";
import type { Model } from "mongoose";
import { Account } from "../models/Account.js";
import { Automation } from "../models/Automation.js";
import { Category } from "../models/Category.js";
import { Entity } from "../models/Entity.js";
import { LoanTransaction } from "../models/LoanTransaction.js";
import { Obligation } from "../models/Obligation.js";
import { PaymentBack } from "../models/PaymentBack.js";
import { Transaction } from "../models/Transaction.js";
import { User } from "../models/User.js";
import { requireAuth } from "../middleware/auth.js";

const router = Router();
router.use(requireAuth);

/**
 * Small safety margin: documents written while this request runs may carry an
 * updatedAt slightly before serverTime. Re-sending a few seconds of changes on
 * the next pull is harmless (clients upsert), missing them is not.
 */
const OVERLAP_MS = 5_000;

const collections: Record<string, Model<any>> = {
  accounts: Account,
  categories: Category,
  entities: Entity,
  transactions: Transaction,
  loans: LoanTransaction,
  obligations: Obligation,
  paymentBacks: PaymentBack,
  automations: Automation,
};

/**
 * GET /sync?since=ISO
 * Returns every document changed after `since` (all documents when omitted)
 * plus the full id list per collection so clients can drop deleted records.
 */
router.get("/", async (req, res) => {
  const serverTime = new Date();
  const sinceRaw = req.query.since as string | undefined;
  const since = sinceRaw ? new Date(sinceRaw) : null;
  if (since && Number.isNaN(since.getTime())) {
    res.status(400).json({ error: "Invalid since" });
    return;
  }

  const user = await User.findById(req.userId).select("-passwordHash").lean();
  if (!user) {
    res.status(404).json({ error: "User not found" });
    return;
  }

  const changedFilter: Record<string, unknown> = { userId: req.userId };
  if (since) changedFilter.updatedAt = { $gt: since };

  const entries = await Promise.all(
    Object.entries(collections).map(async ([name, model]) => {
      const [changed, ids] = await Promise.all([
        model.find(changedFilter).lean(),
        model.find({ userId: req.userId }).distinct("_id"),
      ]);
      return [name, changed, ids.map(String)] as const;
    }),
  );

  const changes: Record<string, unknown[]> = {};
  const ids: Record<string, string[]> = {};
  for (const [name, changed, idList] of entries) {
    changes[name] = changed;
    ids[name] = idList;
  }

  res.json({
    serverTime: new Date(serverTime.getTime() - OVERLAP_MS).toISOString(),
    user,
    changes,
    ids,
  });
});

export default router;
