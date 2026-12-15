import { Router } from "express";
import { z } from "zod";
import { Entity, type EntityDoc } from "../models/Entity.js";
import { Obligation } from "../models/Obligation.js";
import { LoanTransaction } from "../models/LoanTransaction.js";
import { requireAuth } from "../middleware/auth.js";
import { stripUserId } from "../middleware/stripUserId.js";
import { getEntityNetBalancesByCurrency } from "../services/loanService.js";
import { getEntityObligationSummariesByCurrency } from "../services/paymentBackService.js";
import { getEntityActivity } from "../services/entityActivityService.js";
import { User } from "../models/User.js";
import { resolveCurrency, normalizeCurrency } from "../lib/currency.js";
import { clientIdSchema } from "../lib/clientId.js";

const router = Router();
router.use(requireAuth, stripUserId);

/** GET /entities/obligations?from=&to= – all obligations for the user, optionally date-ranged */
router.get("/obligations", async (req, res) => {
  const filter: Record<string, unknown> = { userId: req.userId };
  if (req.query.from || req.query.to) {
    const range: Record<string, Date> = {};
    if (req.query.from) range.$gte = new Date(req.query.from as string);
    if (req.query.to)   range.$lte = new Date(req.query.to as string);
    filter.createdAt = range;
  }
  const obligations = await Obligation.find(filter).sort({ createdAt: -1 });
  res.json(obligations);
});

/** PATCH /entities/obligations/:id – edit the memo of an obligation (loan taken) */
router.patch("/obligations/:id", async (req, res) => {
  const parsed = z.object({ memo: z.string() }).safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: parsed.error.flatten() });
    return;
  }

  const obligation = await Obligation.findOne({
    _id: req.params.id,
    userId: req.userId,
  });
  if (!obligation) {
    res.status(404).json({ error: "Obligation not found" });
    return;
  }

  obligation.memo = parsed.data.memo.trim() || undefined;
  await obligation.save();
  res.json(obligation);
});

const entitySchema = z.object({
  name: z.string().min(1),
  type: z.enum(["person", "charity", "loan", "investment", "other"]).optional(),
  /** Initial action side only — entity itself is bidirectional */
  direction: z.enum(["i_owe", "they_owe_me"]),
  currency: z.string().optional(),
  notes: z.string().optional(),
  initialAmount: z.number().positive().optional(),
  _id: clientIdSchema,
  /** Client id for the initial obligation / loan record */
  initialRecordId: clientIdSchema,
});

function escapeRegExp(value: string): string {
  return value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

function isDuplicateKeyError(error: unknown): error is { code: number } {
  return typeof error === "object" && error !== null && "code" in error && error.code === 11000;
}

router.get("/", async (req, res) => {
  const direction = req.query.direction as string | undefined;
  const entities = await Entity.find({ userId: req.userId }).sort({ name: 1 });

  const withSummary = await Promise.all(
    entities.map(async (entity) => {
      const netRows = await getEntityNetBalancesByCurrency(
        req.userId,
        entity._id.toString(),
        entity.currency ?? "PKR",
      );

      let balancesByCurrency: { currency: string; balance: number }[];
      if (direction === "i_owe") {
        balancesByCurrency = netRows
          .filter((row) => row.balance < 0)
          .map((row) => ({ currency: row.currency, balance: Math.abs(row.balance) }));
      } else if (direction === "they_owe_me") {
        balancesByCurrency = netRows
          .filter((row) => row.balance > 0)
          .map((row) => ({ currency: row.currency, balance: row.balance }));
      } else {
        // Signed balances for callers that want the full picture
        balancesByCurrency = netRows.map((row) => ({
          currency: row.currency,
          balance: row.balance,
        }));
      }

      return {
        ...entity.toObject(),
        balancesByCurrency,
        netByCurrency: netRows,
      };
    }),
  );

  if (direction === "i_owe" || direction === "they_owe_me") {
    // Active on that side of the net, or created on that side (settled / new — for pickers)
    res.json(
      withSummary.filter(
        (e) =>
          e.balancesByCurrency.length > 0 || e.direction === direction,
      ),
    );
    return;
  }

  res.json(withSummary);
});

router.post("/", async (req, res) => {
  const parsed = entitySchema.safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: parsed.error.flatten() });
    return;
  }

  if (parsed.data._id) {
    const existing = await Entity.findOne({ _id: parsed.data._id, userId: req.userId });
    if (existing) {
      res.json(existing);
      return;
    }
  }

  const user = await User.findById(req.userId).select(
    "settings.defaultCurrency",
  );
  const currency = resolveCurrency(
    parsed.data.currency,
    undefined,
    user?.settings?.defaultCurrency ?? "PKR",
  );

  const name = parsed.data.name.trim();
  const duplicate = await Entity.exists({
    userId: req.userId,
    name: { $regex: `^${escapeRegExp(name)}$`, $options: "i" },
  });
  if (duplicate) {
    res.status(409).json({ error: "An entity with this name already exists" });
    return;
  }

  const { initialAmount, initialRecordId, ...entityData } = parsed.data;
  const childId = initialRecordId ? { _id: initialRecordId } : {};
  let entity: EntityDoc;
  try {
    entity = await Entity.create({
      ...entityData,
      name,
      currency,
      userId: req.userId,
    });
  } catch (err) {
    if (isDuplicateKeyError(err)) {
      res.status(409).json({ error: "An entity with this name already exists" });
      return;
    }
    throw err;
  }

  if (initialAmount) {
    try {
      const amount = Math.round(initialAmount);
      if (entity.direction === "i_owe") {
        await Obligation.create({
          ...childId,
          userId: req.userId,
          entityId: entity._id,
          totalDue: amount,
          paid: 0,
          currency,
          status: "pending",
        });
      } else {
        await LoanTransaction.create({
          ...childId,
          userId: req.userId,
          entityId: entity._id,
          type: "loan_given",
          amount,
          currency,
          date: new Date(),
        });
      }
    } catch (err) {
      await Entity.deleteOne({ _id: entity._id, userId: req.userId });
      throw err;
    }
  }

  res.status(201).json(entity);
});

router.get("/:id/activity", async (req, res) => {
  const entity = await Entity.findOne({
    _id: req.params.id,
    userId: req.userId,
  });
  if (!entity) {
    res.status(404).json({ error: "Entity not found" });
    return;
  }

  const activity = await getEntityActivity(req.userId, entity);
  const netRows = await getEntityNetBalancesByCurrency(
    req.userId,
    entity._id.toString(),
    entity.currency ?? "PKR",
  );

  res.json({
    entity,
    activity,
    summary: {
      byCurrency: netRows.map((row) => ({
        currency: row.currency,
        balance: row.balance,
        theyOweMe: row.theyOweMe,
        iOwe: row.iOwe,
      })),
    },
  });
});

router.get("/:id/obligations", async (req, res) => {
  const entity = await Entity.findOne({
    _id: req.params.id,
    userId: req.userId,
  });
  if (!entity) {
    res.status(404).json({ error: "Entity not found" });
    return;
  }

  const obligations = await Obligation.find({
    userId: req.userId,
    entityId: entity._id,
  })
    .sort({ createdAt: 1 })
    .populate("sourceTransactionId", "amount date")
    .populate("automationId", "name percentage");

  const withRemaining = obligations.map((o) => ({
    ...o.toObject(),
    remaining: o.totalDue - o.paid,
  }));

  res.json(withRemaining);
});

router.get("/:id/summary", async (req, res) => {
  const entity = await Entity.findOne({
    _id: req.params.id,
    userId: req.userId,
  });
  if (!entity) {
    res.status(404).json({ error: "Entity not found" });
    return;
  }

  const summary = await getEntityObligationSummariesByCurrency(
    req.userId,
    entity._id.toString(),
    entity.currency ?? "PKR",
  );
  res.json({ entity, byCurrency: summary });
});

const manualObligationSchema = z.object({
  totalDue: z.number().positive(),
  currency: z.string().optional(),
  memo: z.string().optional(),
  _id: clientIdSchema,
});

router.post("/:id/obligations", async (req, res) => {
  const entity = await Entity.findOne({
    _id: req.params.id,
    userId: req.userId,
  });
  if (!entity) {
    res.status(404).json({ error: "Entity not found" });
    return;
  }

  const parsed = manualObligationSchema.safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: parsed.error.flatten() });
    return;
  }

  const user = await User.findById(req.userId).select("settings.defaultCurrency");
  const currency = normalizeCurrency(
    parsed.data.currency ?? entity.currency ?? user?.settings?.defaultCurrency,
    entity.currency ?? "PKR",
  );

  if (parsed.data._id) {
    const existing = await Obligation.findOne({ _id: parsed.data._id, userId: req.userId });
    if (existing) {
      res.json(existing);
      return;
    }
  }

  const memo = parsed.data.memo?.trim();
  const obligation = await Obligation.create({
    ...(parsed.data._id ? { _id: parsed.data._id } : {}),
    userId: req.userId,
    entityId: entity._id,
    totalDue: Math.round(parsed.data.totalDue),
    currency,
    paid: 0,
    status: "pending",
    ...(memo ? { memo } : {}),
  });

  res.status(201).json(obligation);
});

export default router;
