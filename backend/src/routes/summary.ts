import { Router } from "express";
import { z } from "zod";
import type { ReviewStatus } from "../generated/prisma/client";
import { isValidRange, isoDateTime } from "./validation";

export interface SummaryStore {
  transaction: {
    groupBy(args: {
      by: ["category", "reviewStatus"];
      where: {
        reviewStatus: { not: "DISMISSED" };
        occurredAt: { gte: Date; lt: Date };
      };
      _sum: { amountCentavos: true };
      _count: { _all: true };
    }): Promise<
      Array<{
        category: string;
        reviewStatus: ReviewStatus;
        _sum: { amountCentavos: number | null };
        _count: { _all: number };
      }>
    >;
  };
}

interface CategoryTotal {
  category: string;
  totalCentavos: number;
  count: number;
}

const summaryQuerySchema = z
  .object({
    from: isoDateTime,
    to: isoDateTime,
  })
  .refine(isValidRange, { message: "from must be before to", path: ["from"] });

export function createSummaryRouter(db: SummaryStore): Router {
  const router = Router();

  // GET /api/summary?from=&to=  (from inclusive, to exclusive; DISMISSED excluded)
  router.get("/", async (req, res) => {
    const parsed = summaryQuerySchema.safeParse(req.query);
    if (!parsed.success) {
      res.status(400).json({ error: "Invalid query", details: parsed.error.issues });
      return;
    }

    const from = new Date(parsed.data.from);
    const to = new Date(parsed.data.to);

    // Single DB aggregation; category x status groups are few, so final rollup in JS is cheap
    const groups = await db.transaction.groupBy({
      by: ["category", "reviewStatus"],
      where: {
        reviewStatus: { not: "DISMISSED" },
        occurredAt: { gte: from, lt: to },
      },
      _sum: { amountCentavos: true },
      _count: { _all: true },
    });

    const byCategory = new Map<string, CategoryTotal>();
    let totalCentavos = 0;
    let count = 0;
    let pendingReviewCount = 0;

    for (const group of groups) {
      const sum = group._sum.amountCentavos ?? 0;
      const groupCount = group._count._all;

      totalCentavos += sum;
      count += groupCount;
      if (group.reviewStatus === "PENDING_REVIEW") {
        pendingReviewCount += groupCount;
      }

      const entry = byCategory.get(group.category) ?? {
        category: group.category,
        totalCentavos: 0,
        count: 0,
      };
      entry.totalCentavos += sum;
      entry.count += groupCount;
      byCategory.set(group.category, entry);
    }

    res.json({
      from: from.toISOString(),
      to: to.toISOString(),
      totalCentavos,
      count,
      pendingReviewCount,
      byCategory: [...byCategory.values()].sort((a, b) => b.totalCentavos - a.totalCentavos),
    });
  });

  return router;
}
