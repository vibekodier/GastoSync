export const APP_CATEGORIES = [
  "Food",
  "Shopping",
  "Transport",
  "Bills",
  "Groceries",
  "Health",
  "Entertainment",
  "Other",
] as const;

export type AppCategory = (typeof APP_CATEGORIES)[number];
export const DEFAULT_CATEGORY = "Uncategorized";

export type TransactionCategory = AppCategory | typeof DEFAULT_CATEGORY;

interface CategoryRule {
  category: AppCategory;
  pattern: RegExp;
}

// Ordered so specific merchants beat broader ones (e.g. GrabFood -> Food before Grab -> Transport,
// SM Supermarket -> Groceries and SM Tickets -> Entertainment before SM Store -> Shopping).
const MERCHANT_RULES: readonly CategoryRule[] = [
  {
    category: "Food",
    pattern:
      /\b(?:jollibee|mcdo(?:nald(?:'?s)?)?|kfc|chowking|mang\s+inasal|greenwich|red\s+ribbon|goldilocks|max['’]?s|shakey['’]?s?|pizza\s+hut|domino['’]?s?|bonchon|starbucks|dunkin['’]?|tim\s+hortons|zus\s*coffee|pickup\s+coffee|bo['’]?s\s+coffee|milk\s*tea|coco|chatime|grab\s*food|food\s*panda|restaurant|resto|bistro|cafe|coffee|bakery|bakeshop|eatery|carinderia|kainan|samgyup|ramen|burger|pizza|sushi|wings|bento)\b/i,
  },
  {
    category: "Groceries",
    pattern:
      /(?:\b(?:puregold|robinsons?\s+supermarket|sm\s+(?:supermarket|hypermarket)|savemore|landers|s&r|walter\s*mart|all\s*day|shopwise|alfamart|7[\s/-]?eleven|ministop|uncle\s+john['’]?s?|family\s*mart|dali|supermarket|hypermarket|grocer(?:y|ies)|palengke|sari[\s-]?sari)\b|\b7\/11\b)/i,
  },
  {
    category: "Health",
    pattern:
      /\b(?:mercury\s+drug|watsons|south\s*star\s+drug|tgp|the\s+generics\s+pharmacy|rose\s+pharmacy|generika|pharmacy|drug\s*store|hospital|clinic|medical|dental|dentist|doctor|diagnostic|optical|eyeglasses|contact\s+lens(?:es)?)\b/i,
  },
  {
    category: "Entertainment",
    pattern:
      /\b(?:netflix|spotify|disney\+?|youtube|apple\s+music|hbo|prime\s+video|crunchyroll|viu|cinema|movie|ticketnet|sm\s+tickets|steam|playstation|xbox|nintendo|roblox|valorant|mobile\s+legends|codm|genshin|google\s+play|app\s+store|gaming|concert|karaoke|ktv|bowling|arcade)\b/i,
  },
  {
    category: "Bills",
    pattern:
      /\b(?:meralco|maynilad|manila\s+water|prime\s*water|pldt|converge|globe(?:\s+(?:telecom|at\s+home|postpaid|load|fiber))?|smart(?:\s+(?:telecom|communications|postpaid|bro|load))?|dito(?:\s+(?:telecom|telecommunity|load))?|tnt|sky\s*cable|internet|broadband|electric(?:ity)?|water\s+bill|utilit(?:y|ies)|telco|telecom|postpaid|prepaid\s+load|buy\s+load|e-?load|mobile\s+load|rent|condo\s+dues|assoc(?:iation)?\s+dues|insurance|sss|philhealth|pag-?ibig|bir|tuition|school\s+fee|spaylater|lazpaylater|biller|pay\s+bills|bills?)\b/i,
  },
  {
    category: "Transport",
    pattern:
      /\b(?:angkas|move\s*it|joyride|grab\s*car|grab\s*express|grab|lalamove|lrt|mrt|pnr|beep|jeep(?:ney)?|tricycle|taxi|uv\s+express|bus|toll|easytrip|autosweep|rfid|shell|petron|caltex|seaoil|cleanfuel|unioil|phoenix|gasoline|fuel|diesel|parking|cebu\s*pacific|philippine\s+airlines|airasia)\b/i,
  },
];

// Stricter rules for receipt line items so words like "smart" (smart watch),
// "coffee" (coffee mug), "food" (dog food), or "globe" (snow globe) do not false-positive.
const ITEM_RULES: readonly CategoryRule[] = [
  {
    category: "Health",
    pattern:
      /\b(?:paracetamol|biogesic|neozep|bioflu|ibuprofen|antibiotic|multivitamin|vitamins?|prescription|contact\s+lens(?:es)?|bandage|antiseptic|thermometer|face\s+mask)\b/i,
  },
  {
    category: "Groceries",
    pattern: /\b(?:supermarket|grocer(?:y|ies)|coffee\s+beans|instant\s+coffee|rice\s+\d+\s*kg)\b/i,
  },
  {
    category: "Food",
    pattern: /\b(?:jollibee|mcdonald['’]?s?|starbucks|dunkin['’]?|grab\s*food|food\s*panda|milk\s*tea)\b/i,
  },
  {
    category: "Entertainment",
    pattern: /\b(?:steam\s+wallet|playstation|xbox|nintendo|roblox|valorant|mobile\s+legends|spotify|netflix)\b/i,
  },
  {
    category: "Bills",
    pattern: /\b(?:meralco|maynilad|pldt|converge|prepaid\s+load|mobile\s+load|e-?load)\b/i,
  },
  {
    category: "Transport",
    pattern: /\b(?:easytrip|autosweep|rfid|beep\s+card|engine\s+oil|motor\s+oil)\b/i,
  },
];

const SHOPPING_MERCHANT_PATTERN =
  /\b(?:shopee\w*|lazada\w*|tik\s*tok\w*|shein|zalora|temu|uniqlo|h&m|zara|sm\s+store|sm\s+department|robinsons?\s+dept|ikea|ace\s+hardware|mr\.?\s*diy|miniso|daiso|national\s+book\s*store|power\s+mac|beyond\s+the\s+box|datablitz|decathlon|nike|adidas)\b/i;

const CATEGORY_LOOKUP = new Map<string, AppCategory>(
  APP_CATEGORIES.map((category) => [category.toLowerCase(), category]),
);

/**
 * Normalizes a category string to one of the canonical app categories (case-insensitive).
 * Returns null for blank, "Uncategorized", or unrecognized values.
 */
export function normalizeCategory(raw: string | null | undefined): AppCategory | null {
  if (!raw) return null;
  return CATEGORY_LOOKUP.get(raw.trim().toLowerCase()) ?? null;
}

/**
 * Deterministic keyword-based categorizer for Philippine merchants and receipt items.
 * Falls back to "Uncategorized" when no rule matches.
 */
export function categorizeTransaction(input: {
  merchant: string;
  items?: ReadonlyArray<{ name: string }>;
}): TransactionCategory {
  const merchant = input.merchant.trim();

  for (const rule of MERCHANT_RULES) {
    if (rule.pattern.test(merchant)) {
      return rule.category;
    }
  }

  if (input.items && input.items.length > 0) {
    const itemsText = input.items.map((item) => item.name).join(" ");
    for (const rule of ITEM_RULES) {
      if (rule.pattern.test(itemsText)) {
        return rule.category;
      }
    }
  }

  if (SHOPPING_MERCHANT_PATTERN.test(merchant)) {
    return "Shopping";
  }

  return DEFAULT_CATEGORY;
}

/**
 * Preserves a valid normalized app category (e.g. from Tier 3 LLM) when provided;
 * otherwise runs deterministic keyword categorization.
 */
export function resolveTransactionCategory(input: {
  category?: string | null;
  merchant: string;
  items?: ReadonlyArray<{ name: string }>;
}): TransactionCategory {
  return normalizeCategory(input.category) ?? categorizeTransaction(input);
}
