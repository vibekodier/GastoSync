import { Router } from "express";
import { z } from "zod";
import { Prisma, type ReviewStatus } from "../generated/prisma/client";
import type { TransactionWithItems } from "../services/reconciliation";
import {
  MAX_INT32,
  int32IdString,
  isValidRange,
  isoDateTime,
  reviewStatusSchema,
} from "./validation";

export interface TransactionListWhere {
  reviewStatus?: ReviewStatus;
  occurredAt?: { gte?: Date; lt?: Date };
  // Keyset pagination: rows strictly "after" the cursor in (occurredAt DESC, id DESC) order
  OR?: [{ occurredAt: { lt: Date } }, { occurredAt: Date; id: { lt: number } }];
}

export interface TransactionCreate {
  amountCentavos: number;
  merchant: string;
  category: string;
  paymentMethod: string | null;
  occurredAt: Date;
  reviewStatus: ReviewStatus;
}

export interface TransactionPatch {
  merchant?: string;
  category?: string;
  reviewStatus?: ReviewStatus;
}

export interface TransactionsStore {
  transaction: {
    findMany(args: {
      where: TransactionListWhere;
      orderBy: [{ occurredAt: "desc" }, { id: "desc" }];
      take: number;
      include: { items: true };
    }): Promise<TransactionWithItems[]>;
    create(args: {
      data: TransactionCreate;
      include: { items: true };
    }): Promise<TransactionWithItems>;
    update(args: {
      where: { id: number };
      data: TransactionPatch;
      include: { items: true };
    }): Promise<TransactionWithItems>;
    delete(args: { where: { id: number } }): Promise<unknown>;
  };
}

/**
 * Opaque cursor `<occurredAtMs>_<id>`. Encodes the sort key itself (not just the id)
 * so paging stays correct even if the cursor row is confirmed/dismissed out of the
 * current filter between page loads.
 */
const cursorSchema = z
  .string()
  .regex(/^\d{1,15}_[1-9]\d{0,9}$/, "invalid cursor")
  .transform((value) => {
    const [ms, id] = value.split("_");
    return { occurredAt: new Date(Number(ms)), id: Number(id) };
  })
  .refine((cursor) => cursor.id <= MAX_INT32, "invalid cursor");

function encodeCursor(tx: { occurredAt: Date; id: number }): string {
  return `${tx.occurredAt.getTime()}_${tx.id}`;
}

const listQuerySchema = z
  .object({
    status: reviewStatusSchema.optional(),
    from: isoDateTime.optional(),
    to: isoDateTime.optional(),
    limit: z.coerce.number().int().min(1).max(100).default(50),
    cursor: cursorSchema.optional(),
  })
  .refine(isValidRange, { message: "from must be before to", path: ["from"] });

const idParamsSchema = z.object({ id: int32IdString });

const createBodySchema = z.strictObject({
  amountCentavos: z.number().int().min(1).max(MAX_INT32),
  merchant: z.string().trim().min(1).max(200),
  category: z.string().trim().min(1).max(100).default("Uncategorized"),
  paymentMethod: z.string().trim().min(1).max(100).nullable().optional(),
  occurredAt: isoDateTime.optional(),
  reviewStatus: z.enum(["CONFIRMED", "PENDING_REVIEW"]).default("CONFIRMED"),
});

const patchBodySchema = z
  .strictObject({
    merchant: z.string().trim().min(1).max(200).optional(),
    category: z.string().trim().min(1).max(100).optional(),
    reviewStatus: reviewStatusSchema.optional(),
  })
  .refine((body) => Object.keys(body).length > 0, {
    message: "At least one of merchant, category, reviewStatus is required",
  });

export function createTransactionsRouter(db: TransactionsStore): Router {
  const router = Router();

  // GET /api/transactions?status=&from=&to=&limit=&cursor=  (from inclusive, to exclusive)
  router.get("/", async (req, res) => {
    const parsed = listQuerySchema.safeParse(req.query);
    if (!parsed.success) {
      res.status(400).json({ error: "Invalid query", details: parsed.error.issues });
      return;
    }

    const { status, from, to, limit, cursor } = parsed.data;
    const where: TransactionListWhere = {};
    if (status) {
      where.reviewStatus = status;
    }
    if (from || to) {
      where.occurredAt = {};
      if (from) where.occurredAt.gte = new Date(from);
      if (to) where.occurredAt.lt = new Date(to);
    }
    if (cursor) {
      where.OR = [
        { occurredAt: { lt: cursor.occurredAt } },
        { occurredAt: cursor.occurredAt, id: { lt: cursor.id } },
      ];
    }

    // Fetch one extra row to know if another page exists without a COUNT query
    const rows = await db.transaction.findMany({
      where,
      orderBy: [{ occurredAt: "desc" }, { id: "desc" }],
      take: limit + 1,
      include: { items: true },
    });

    const hasMore = rows.length > limit;
    const data = hasMore ? rows.slice(0, limit) : rows;
    const last = data.at(-1);

    res.json({ data, nextCursor: hasMore && last ? encodeCursor(last) : null });
  });

  // POST /api/transactions  (manual expense entry; not linked to any RawEvent)
  router.post("/", async (req, res) => {
    const body = createBodySchema.safeParse(req.body);
    if (!body.success) {
      res.status(400).json({ error: "Invalid request body", details: body.error.issues });
      return;
    }

    const { amountCentavos, merchant, category, paymentMethod, occurredAt, reviewStatus } =
      body.data;

    const created = await db.transaction.create({
      data: {
        amountCentavos,
        merchant,
        category,
        paymentMethod: paymentMethod ?? null,
        occurredAt: occurredAt ? new Date(occurredAt) : new Date(),
        reviewStatus,
      },
      include: { items: true },
    });

    res.status(201).json(created);
  });

  // PATCH /api/transactions/:id  { merchant?, category?, reviewStatus? }
  router.patch("/:id", async (req, res) => {
    const params = idParamsSchema.safeParse(req.params);
    if (!params.success) {
      res.status(400).json({ error: "Invalid transaction id", details: params.error.issues });
      return;
    }

    const body = patchBodySchema.safeParse(req.body);
    if (!body.success) {
      res.status(400).json({ error: "Invalid request body", details: body.error.issues });
      return;
    }

    try {
      const updated = await db.transaction.update({
        where: { id: params.data.id },
        data: body.data,
        include: { items: true },
      });
      res.json(updated);
    } catch (error) {
      if (error instanceof Prisma.PrismaClientKnownRequestError && error.code === "P2025") {
        res.status(404).json({ error: "Transaction not found" });
        return;
      }
      throw error;
    }
  });

  // DELETE /api/transactions/:id  (cascades TransactionItem rows; leaves RawEvent intact)
  router.delete("/:id", async (req, res) => {
    const params = idParamsSchema.safeParse(req.params);
    if (!params.success) {
      res.status(400).json({ error: "Invalid transaction id", details: params.error.issues });
      return;
    }

    try {
      await db.transaction.delete({ where: { id: params.data.id } });
      res.status(204).send();
    } catch (error) {
      if (error instanceof Prisma.PrismaClientKnownRequestError && error.code === "P2025") {
        res.status(404).json({ error: "Transaction not found" });
        return;
      }
      throw error;
    }
  });

  return router;
}
