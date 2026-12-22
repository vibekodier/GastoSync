import { z } from "zod";
import { ReviewStatus } from "../generated/prisma/enums";

export const MAX_INT32 = 2_147_483_647;

/** ISO 8601 datetime with `Z` or an explicit offset (e.g. `+08:00`). */
export const isoDateTime = z.iso.datetime({ offset: true });

export const reviewStatusSchema = z.enum(ReviewStatus);

/**
 * Positive decimal integer string that fits a Postgres INT column.
 * Rejects `1.5`, `0x10`, `1e3`, and values that would make Prisma throw (-> 500).
 */
export const int32IdString = z
  .string()
  .regex(/^[1-9]\d{0,9}$/, "must be a positive integer")
  .transform((value) => Number(value))
  .refine((value) => value <= MAX_INT32, "must fit a 32-bit integer");

/** Half-open `[from, to)` range check for optional or required ISO bounds. */
export function isValidRange(range: { from?: string; to?: string }): boolean {
  if (!range.from || !range.to) {
    return true;
  }
  return new Date(range.from).getTime() < new Date(range.to).getTime();
}
