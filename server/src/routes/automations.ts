import { Router } from "express";
import { z } from "zod";
import { Automation } from "../models/Automation.js";
import { Entity } from "../models/Entity.js";
import { requireAuth } from "../middleware/auth.js";
import { stripUserId } from "../middleware/stripUserId.js";
import { User } from "../models/User.js";
import { resolveCurrency } from "../lib/currency.js";
import { clientIdSchema, withClientId } from "../lib/clientId.js";

const router = Router();
router.use(requireAuth, stripUserId);

function escapeRegExp(value: string): string {
  return value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

const automationSchema = z
  .object({
    _id: clientIdSchema,
    /** Client id for the entity created from newEntityName (offline apps). */
    newEntityId: clientIdSchema,
    name: z.string().min(1),
    percentage: z.number().min(0).max(100),
    targetEntityId: z.string().optional(),
    newEntityName: z.string().min(1).optional(),
    entityType: z
      .enum(["person", "charity", "loan", "investment", "other"])
      .optional(),
    entityCurrency: z.string().optional(),
  })
  .refine((d) => d.targetEntityId || d.newEntityName, {
    message: "Select an entity or provide a new entity name",
  });

router.get("/", async (req, res) => {
  const automations = await Automation.find({ userId: req.userId })
    .sort({ createdAt: -1 })
    .populate("targetEntityId", "name direction type");

  res.json(automations);
});

router.post("/", async (req, res) => {
  const parsed = automationSchema.safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: parsed.error.flatten() });
    return;
  }

  const data = parsed.data;
  let targetEntityId = data.targetEntityId;

  // Replayed request from an offline client: it was already created.
  if (data._id) {
    const existing = await Automation.findOne({ _id: data._id, userId: req.userId })
      .populate("targetEntityId", "name direction type");
    if (existing) {
      res.json(existing);
      return;
    }
  }
  const createdEarlier = data.newEntityId
    ? await Entity.findOne({ _id: data.newEntityId, userId: req.userId })
    : null;

  if (createdEarlier) {
    targetEntityId = createdEarlier._id.toString();
  } else if (data.newEntityName) {
    const entityName = data.newEntityName.trim();
    const duplicate = await Entity.exists({
      userId: req.userId,
      deletedAt: null,
      name: { $regex: `^${escapeRegExp(entityName)}$`, $options: "i" },
    });
    if (duplicate) {
      res.status(409).json({ error: "An entity with this name already exists" });
      return;
    }

    const user = await User.findById(req.userId).select(
      "settings.defaultCurrency",
    );
    const currency = resolveCurrency(
      data.entityCurrency,
      undefined,
      user?.settings?.defaultCurrency ?? "PKR",
    );
    const entity = await Entity.create(
      withClientId(
        {
          userId: req.userId,
          name: entityName,
          direction: "i_owe",
          type: data.entityType ?? "other",
          currency,
        },
        data.newEntityId,
      ),
    );
    targetEntityId = entity._id.toString();
  } else {
    const entity = await Entity.findOne({
      _id: targetEntityId,
      userId: req.userId,
      deletedAt: null,
    });
    if (!entity) {
      res.status(400).json({ error: "Entity not found" });
      return;
    }
  }

  const automation = await Automation.create(
    withClientId(
      {
        userId: req.userId,
        name: data.name,
        percentage: data.percentage,
        targetEntityId,
        active: true,
      },
      data._id,
    ),
  );

  const populated = await automation.populate(
    "targetEntityId",
    "name direction type",
  );
  res.status(201).json(populated);
});

router.patch("/:id", async (req, res) => {
  const updates = z
    .object({
      name: z.string().min(1).optional(),
      percentage: z.number().min(0).max(100).optional(),
      active: z.boolean().optional(),
    })
    .safeParse(req.body);

  if (!updates.success) {
    res.status(400).json({ error: updates.error.flatten() });
    return;
  }

  const automation = await Automation.findOneAndUpdate(
    { _id: req.params.id, userId: req.userId },
    updates.data,
    { new: true },
  ).populate("targetEntityId", "name direction type");

  if (!automation) {
    res.status(404).json({ error: "Automation not found" });
    return;
  }

  res.json(automation);
});

router.delete("/:id", async (req, res) => {
  const result = await Automation.deleteOne({
    _id: req.params.id,
    userId: req.userId,
  });
  if (result.deletedCount === 0) {
    res.status(404).json({ error: "Automation not found" });
    return;
  }
  res.json({ ok: true });
});

export default router;
