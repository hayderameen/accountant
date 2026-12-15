import { Router } from "express";
import { z } from "zod";
import { Account } from "../models/Account.js";
import { Transaction } from "../models/Transaction.js";
import { PaymentBack } from "../models/PaymentBack.js";
import { requireAuth } from "../middleware/auth.js";
import { stripUserId } from "../middleware/stripUserId.js";
import { onIncomeCreated } from "../services/automationEngine.js";
import { Entity } from "../models/Entity.js";
import { Category } from "../models/Category.js";
import { User } from "../models/User.js";
import { resolveCurrency } from "../lib/currency.js";
import { recordPaymentBack, getRemainingObligationForCurrency, assertPaymentWithinRemaining } from "../services/paymentBackService.js";
import { deleteTransaction } from "../services/transactionDeleteService.js";
import { clientIdSchema } from "../lib/clientId.js";

const router = Router();
router.use(requireAuth, stripUserId);

const transactionSchema = z.object({
  type: z.enum(["income", "expense", "transfer"]),
  amount: z.number().positive(),
  date: z
    .string()
    .datetime()
    .or(z.string().regex(/^\d{4}-\d{2}-\d{2}/)),
  accountId: z.string(),
  categoryId: z.string().optional(),
  toAccountId: z.string().optional(),
  entityId: z.string().optional(),
  currency: z.string().optional(),
  memo: z.string().optional(),
  _id: clientIdSchema,
});

function applyBalanceDelta(type: string, amount: number): number {
  if (type === "income") return amount;
  if (type === "expense") return -amount;
  return 0;
}

function escapeRegExp(value: string): string {
  return value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

router.get("/search", async (req, res) => {
  const query = String(req.query.q ?? "").trim();
  if (!query) {
    res.json([]);
    return;
  }

  const regex = new RegExp(escapeRegExp(query.slice(0, 100)), "i");
  const [accountIds, categoryIds, entityIds] = await Promise.all([
    Account.find({ userId: req.userId, name: regex }).distinct("_id"),
    Category.find({ userId: req.userId, name: regex }).distinct("_id"),
    Entity.find({ userId: req.userId, name: regex }).distinct("_id"),
  ]);

  const textMatches: Record<string, unknown>[] = [
    { memo: regex },
    { type: regex },
    { currency: regex },
    { source: regex },
    { externalUid: regex },
  ];

  if (accountIds.length) {
    textMatches.push(
      { accountId: { $in: accountIds } },
      { toAccountId: { $in: accountIds } },
    );
  }
  if (categoryIds.length) textMatches.push({ categoryId: { $in: categoryIds } });
  if (entityIds.length) textMatches.push({ entityId: { $in: entityIds } });

  const normalized = query.toLowerCase();
  if ("loan repayment".includes(normalized)) {
    textMatches.push({ entityId: { $exists: true }, type: "expense" });
  }
  if ("loan received".includes(normalized)) {
    textMatches.push({ entityId: { $exists: true }, type: "income" });
  }

  const transactions = await Transaction.find({
    userId: req.userId,
    $or: textMatches,
  })
    .sort({ date: -1 })
    .populate("accountId", "name")
    .populate("categoryId", "name type")
    .populate("toAccountId", "name")
    .populate("entityId", "name direction")
    .select("+entityId")
    .limit(1000);

  res.json(transactions);
});

router.get("/", async (req, res) => {
  const filter: Record<string, unknown> = { userId: req.userId };

  if (req.query.accountId) {
    // Include transfers into the account, not just ones paid from it
    filter.$or = [
      { accountId: req.query.accountId },
      { toAccountId: req.query.accountId },
    ];
  }
  if (req.query.categoryId) filter.categoryId = req.query.categoryId;
  if (req.query.type) filter.type = req.query.type;
  if (req.query.from || req.query.to) {
    filter.date = {};
    if (req.query.from)
      (filter.date as Record<string, Date>).$gte = new Date(
        req.query.from as string,
      );
    if (req.query.to)
      (filter.date as Record<string, Date>).$lte = new Date(
        req.query.to as string,
      );
  }

  const hasDateRange = req.query.from || req.query.to;
  const limit = hasDateRange ? 5000 : 200;

  const transactions = await Transaction.find(filter)
    .sort({ date: -1 })
    .populate("accountId", "name")
    .populate("categoryId", "name type")
    .populate("toAccountId", "name")
    .select("+entityId")
    .limit(limit);

  res.json(transactions);
});

router.post("/", async (req, res) => {
  const parsed = transactionSchema.safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: parsed.error.flatten() });
    return;
  }

  const data = parsed.data;
  const amountCents = Math.round(data.amount);

  if (data._id) {
    const existing = await Transaction.findOne({ _id: data._id, userId: req.userId });
    if (existing) {
      res.json(existing);
      return;
    }
  }

  if (data.type === "transfer" && !data.toAccountId) {
    res.status(400).json({ error: "toAccountId required for transfers" });
    return;
  }

  const account = await Account.findOne({
    _id: data.accountId,
    userId: req.userId,
  });
  if (!account) {
    res.status(404).json({ error: "Account not found" });
    return;
  }

  const user = await User.findById(req.userId).select(
    "settings.defaultCurrency",
  );
  const currency = resolveCurrency(
    data.currency,
    account.currency,
    user?.settings?.defaultCurrency ?? "PKR",
  );

  if (data.type === "expense" && data.entityId) {
    const entity = await Entity.findOne({
      _id: data.entityId,
      userId: req.userId,
    });
    if (!entity) {
      res.status(400).json({ error: "Entity not found" });
      return;
    }
    const remaining = await getRemainingObligationForCurrency(
      req.userId,
      data.entityId,
      currency,
      entity.currency ?? "PKR",
    );
    if (remaining > 0) {
      try {
        assertPaymentWithinRemaining(amountCents, remaining, currency);
      } catch (err) {
        res.status(400).json({
          error: err instanceof Error ? err.message : "Payment exceeds amount owed",
        });
        return;
      }
    }
  }

  if (data.type === "transfer") {
    const toAccount = await Account.findOne({
      _id: data.toAccountId,
      userId: req.userId,
    });
    if (!toAccount) {
      res.status(404).json({ error: "Destination account not found" });
      return;
    }
    account.balance -= amountCents;
    toAccount.balance += amountCents;
    await account.save();
    await toAccount.save();
  } else {
    account.balance += applyBalanceDelta(data.type, amountCents);
    await account.save();
  }

  const transaction = await Transaction.create({
    ...(data._id ? { _id: data._id } : {}),
    userId: req.userId,
    type: data.type,
    amount: amountCents,
    date: new Date(data.date),
    accountId: data.accountId,
    categoryId: data.categoryId,
    toAccountId: data.toAccountId,
    entityId: data.entityId,
    currency,
    memo: data.memo,
  });

  if (data.type === "income") {
    await onIncomeCreated(
      req.userId,
      transaction._id.toString(),
      amountCents,
      "app",
    );
  }

  if (data.type === "expense" && data.entityId) {
    const entity = await Entity.findOne({
      _id: data.entityId,
      userId: req.userId,
    });
    if (!entity) {
      res.status(400).json({ error: "Entity not found" });
      return;
    }

    const remaining = await getRemainingObligationForCurrency(
      req.userId,
      data.entityId,
      currency,
      entity.currency ?? "PKR",
    );
    if (remaining > 0) {
      try {
        await recordPaymentBack({
          userId: req.userId,
          entityId: data.entityId,
          transactionId: transaction._id.toString(),
          totalAmount: amountCents,
          currency,
          date: new Date(data.date),
          entityDefaultCurrency: entity.currency ?? "PKR",
        });
      } catch (err) {
        await Transaction.deleteOne({ _id: transaction._id });
        account.balance -= applyBalanceDelta(data.type, amountCents);
        await account.save();
        res.status(400).json({
          error: err instanceof Error ? err.message : "Payment failed",
        });
        return;
      }
    }
  }

  res.status(201).json(transaction);
});

const transactionUpdateSchema = z.object({
  memo: z.string().optional(),
  amount: z.number().positive().optional(),
  date: z
    .string()
    .datetime()
    .or(z.string().regex(/^\d{4}-\d{2}-\d{2}/))
    .optional(),
});

/**
 * PATCH /transactions/:id – memo is always editable. Amount and date only for
 * plain expenses that are not tied to a loan (entity / payment-back).
 */
router.patch("/:id", async (req, res) => {
  const parsed = transactionUpdateSchema.safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: parsed.error.flatten() });
    return;
  }

  const transaction = await Transaction.findOne({
    _id: req.params.id,
    userId: req.userId,
  });
  if (!transaction) {
    res.status(404).json({ error: "Transaction not found" });
    return;
  }

  const { memo, amount, date } = parsed.data;
  const wantsAmountOrDate = amount !== undefined || date !== undefined;

  if (wantsAmountOrDate) {
    const linkedToLoan =
      Boolean(transaction.entityId) ||
      Boolean(
        await PaymentBack.exists({
          userId: req.userId,
          transactionId: transaction._id,
        }),
      );
    if (transaction.type !== "expense" || linkedToLoan) {
      res.status(400).json({
        error:
          "Only the memo can be edited: amount and date are editable for plain expenses only",
      });
      return;
    }
  }

  if (amount !== undefined) {
    const amountCents = Math.round(amount);
    const delta = amountCents - transaction.amount;
    if (delta !== 0) {
      const account = await Account.findOne({
        _id: transaction.accountId,
        userId: req.userId,
      });
      if (account) {
        account.balance -= delta;
        await account.save();
      }
      transaction.amount = amountCents;
    }
  }

  if (date !== undefined) transaction.date = new Date(date);
  if (memo !== undefined) {
    const trimmed = memo.trim();
    transaction.memo = trimmed || undefined;
  }

  await transaction.save();
  const populated = await Transaction.findById(transaction._id)
    .populate("accountId", "name")
    .populate("categoryId", "name type")
    .populate("toAccountId", "name");

  res.json(populated);
});

router.delete("/:id", async (req, res) => {
  try {
    const result = await deleteTransaction(req.userId, req.params.id);
    res.json(result);
  } catch (err) {
    const message = err instanceof Error ? err.message : "Delete failed";
    const status = message === "Transaction not found" ? 404 : 400;
    res.status(status).json({ error: message });
  }
});

export default router;
