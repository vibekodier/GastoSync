-- CreateSchema
CREATE SCHEMA IF NOT EXISTS "public";

-- CreateEnum
CREATE TYPE "EventSource" AS ENUM ('SMS_GCASH', 'GMAIL_SHOPEE', 'GMAIL_LAZADA', 'GMAIL_TIKTOK');

-- CreateEnum
CREATE TYPE "RawEventStatus" AS ENUM ('PENDING', 'PARSED', 'IGNORED', 'FAILED');

-- CreateEnum
CREATE TYPE "ReviewStatus" AS ENUM ('PENDING_REVIEW', 'CONFIRMED', 'DISMISSED');

-- CreateTable
CREATE TABLE "raw_events" (
    "id" SERIAL NOT NULL,
    "source" "EventSource" NOT NULL,
    "idempotencyKey" TEXT NOT NULL,
    "externalRef" TEXT,
    "rawPayload" TEXT NOT NULL,
    "receivedAt" TIMESTAMP(3) NOT NULL,
    "status" "RawEventStatus" NOT NULL DEFAULT 'PENDING',
    "errorReason" TEXT,

    CONSTRAINT "raw_events_pkey" PRIMARY KEY ("id")
);

-- CreateTable
CREATE TABLE "transactions" (
    "id" SERIAL NOT NULL,
    "amountCentavos" INTEGER NOT NULL,
    "merchant" TEXT NOT NULL,
    "category" TEXT NOT NULL DEFAULT 'Uncategorized',
    "paymentMethod" TEXT,
    "occurredAt" TIMESTAMP(3) NOT NULL,
    "reviewStatus" "ReviewStatus" NOT NULL DEFAULT 'PENDING_REVIEW',
    "paymentEventId" INTEGER,
    "receiptEventId" INTEGER,

    CONSTRAINT "transactions_pkey" PRIMARY KEY ("id")
);

-- CreateTable
CREATE TABLE "transaction_items" (
    "id" SERIAL NOT NULL,
    "transactionId" INTEGER NOT NULL,
    "name" TEXT NOT NULL,
    "quantity" INTEGER NOT NULL DEFAULT 1,
    "priceCentavos" INTEGER NOT NULL,
    "category" TEXT,

    CONSTRAINT "transaction_items_pkey" PRIMARY KEY ("id")
);

-- CreateIndex
CREATE UNIQUE INDEX "raw_events_idempotencyKey_key" ON "raw_events"("idempotencyKey");

-- CreateIndex
CREATE UNIQUE INDEX "raw_events_source_externalRef_key" ON "raw_events"("source", "externalRef");

-- CreateIndex
CREATE UNIQUE INDEX "transactions_paymentEventId_key" ON "transactions"("paymentEventId");

-- CreateIndex
CREATE UNIQUE INDEX "transactions_receiptEventId_key" ON "transactions"("receiptEventId");

-- CreateIndex
CREATE INDEX "transactions_occurredAt_idx" ON "transactions"("occurredAt");

-- CreateIndex
CREATE INDEX "transactions_reviewStatus_idx" ON "transactions"("reviewStatus");

-- CreateIndex
CREATE INDEX "transactions_amountCentavos_occurredAt_idx" ON "transactions"("amountCentavos", "occurredAt");

-- AddForeignKey
ALTER TABLE "transactions" ADD CONSTRAINT "transactions_paymentEventId_fkey" FOREIGN KEY ("paymentEventId") REFERENCES "raw_events"("id") ON DELETE SET NULL ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "transactions" ADD CONSTRAINT "transactions_receiptEventId_fkey" FOREIGN KEY ("receiptEventId") REFERENCES "raw_events"("id") ON DELETE SET NULL ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "transaction_items" ADD CONSTRAINT "transaction_items_transactionId_fkey" FOREIGN KEY ("transactionId") REFERENCES "transactions"("id") ON DELETE CASCADE ON UPDATE CASCADE;
