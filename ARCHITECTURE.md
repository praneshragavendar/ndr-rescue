# Architecture

## The flow

```
   TMS sandbox                         NDR Rescue (one Java service)                         People
 ┌─────────────┐  poll every 5 min  ┌──────────────────────────────────────────┐
 │ /v1/ndr     │ ─────────────────▶ │ NdrIntake (poller + webhook, one         │
 │ (paginated) │  ndr.created       │ "seen" set, so no duplicate chats)       │
 │ webhook     │ ─────────────────▶ └───────────────┬──────────────────────────┘
 │             │                                    │ start conversation
 │             │                    ┌───────────────▼──────────────────────────┐   web chat   ┌──────────┐
 │             │                    │ Agent (orchestrator)                     │ ◀──────────▶ │ Customer │
 │             │                    │  1. safety: STOP, abuse, discounts       │  /chat/{id}  └──────────┘
 │             │                    │  2. understand: MessageParser (rules)    │
 │             │                    │     → LLM only if unsure (masked text)   │   console    ┌──────────┐
 │             │                    │  3. collect: slot / address / payment    │ ◀──────────▶ │ NDR desk │
 │             │  write-back        │  4. read back, wait for "yes"            │  /console    └──────────┘
 │ /shipments  │ ◀───────────────── │  5. write once to TMS (TmsClient)        │
 │ /pincodes   │                    │  + reminder / handoff job (every 15 s)   │
 └─────────────┘                    └──────────────────────────────────────────┘
```

## Packages

| Package | What it holds |
|---|---|
| `tms` | `TmsClient`: rate limit, retries, backoff, pagination, idempotency keys. `RateLimiter`: sliding 60-second window per key. |
| `agent` | `Agent`: the conversation state machine. `MessageParser`: rule-based understanding in 4 languages. `Lang`: language detection. `Replies`: every message in 4 languages. `GeminiClassifier`: optional LLM fallback. |
| `store` | `Conversation`, timeline `Event`s, `Proposal` (what we will write), the in-memory store, opt-out list. |
| `ops` | `Metrics` for the console, `NdrIntake` for polling, webhook and demo NDRs. |
| `web` | `WebServer`: all HTTP routes on the JDK's built-in server. |
| `brand` | Per-brand tone, allowed actions and languages (`brands.json`). |
| `sim` | `FakeTms`: a local copy of the TMS that fails on purpose, used by the tests and the eval. |
| `eval` | `EvalRunner`: plays the 300 sample chats and scores them. |

## Data model

All in memory (`store/`). One `Conversation` per NDR chat:

| Field | Meaning |
|---|---|
| `id`, `awb`, `ndrId`, `brand`, `reasonCode`, `courierRemark`, `city`, `codAmount` | From the TMS NDR |
| `customerName`, `customerPhone` | From the NDR; never returned by the API or logged (phone shown masked) |
| `tmsKey` | The TMS key this chat must use; never returned or logged |
| `language` | en, hinglish, hi or ta; updated from each customer message |
| `status` | WAITING_CUSTOMER, AWAITING_CONFIRMATION, RESOLVED, HANDED_TO_OPS, CLOSED, OPTED_OUT |
| `pending` (`Proposal`) | What we read back and will write: type (reattempt / address_update / prepaid / rto), date, slot, line1, landmark, city, pincode, reason |
| `address` (`AddressDraft`) | Address parts collected over several messages, plus pincodes we refused |
| `draftDayOffset`, `draftSlot` | Half-collected re-attempt slot |
| `outcome` | Final result: reattempt, address_update, prepaid, rto, opt_out, close_politely, no_reply |
| `humanTakeover`, `reminderSent` | Desk control and the one-reminder rule |
| `messages[]` | `{role: customer/agent/ops, text, at}` |
| `events[]` | Timeline `{at, type, detail}`: ndr_received, customer_message (masked), agent_reply, llm, pincode_check, tms_write, handed_to_ops, … |
| `llmCalls`, `llmTokens` | For the cost-per-rescue metric |

`ConversationStore` also keeps: hashed phone numbers that opted out (so a new NDR for them gets no message), and the idempotency keys of writes the TMS accepted.

## Conversation states

```
WAITING_CUSTOMER ──(details complete)──▶ AWAITING_CONFIRMATION ──("yes" + TMS ok)──▶ RESOLVED
      ▲    │                                  │   ("no" / correction)
      │    │                                  └──────────────▶ WAITING_CUSTOMER
      │    ├──(abuse)────────▶ CLOSED       (polite close, no write-back)
      │    ├──(STOP)─────────▶ OPTED_OUT    (TMS opt-out, never messaged again)
      │    └──(silent: 1 reminder, then)──▶ HANDED_TO_OPS
      └──(customer replies after handoff)──┘
TMS write fails after all retries ─────────▶ HANDED_TO_OPS (desk follows up)
```

STOP is checked before anything else, even during a human takeover.

## No double reschedules, even when responses are lost

The contest's TMS "sometimes loses the response to a write that succeeded". If we just retry, the courier gets the job twice. So:

1. **Idempotency-Key on every write.** The key is a hash of `awb + action + payload`, so it is the same for every retry, a second "yes", a second conversation for the same shipment, or after our app restarts. The TMS dedupes on this key (Karan: "If you send an Idempotency-Key header we dedupe on our side").
2. **Local record.** After a write is accepted we remember its key and never send it again.
3. **409 is success.** If the TMS says "already done", we treat it as done.
4. **The JDK's own POST retry is off** (`sun.net.http.retryPost=false`), so only our code decides when to retry.

The eval runs every write against a fake TMS that applies it and then throws away 20% of the responses (40% in a harsher run). Result: 0 double writes.

## Retries, limits, pagination

- **Rate limit:** our own limiter allows at most 30 requests per 60 seconds per key, so we wait instead of getting a 429. If a 429 comes anyway, we wait for `Retry-After`, and that doesn't use up a retry.
- **5xx and timeouts:** up to 6 attempts, backoff 400 ms, 800 ms, 1.6 s … capped at 8 s, plus up to 30% random jitter, so many retries don't hit the TMS at the same moment.
- **Gives up honestly:** after the last attempt the customer is told the desk will follow up, and the chat is marked `HANDED_TO_OPS`.
- **Pagination:** `listNdrs` follows `next_page` until it is `null` (50 per page).
- **Reading the NDR for the test hook:** `GET /v1/ndr?awb=`, accepting the item list under `data`, `items` or `results`, since the docs don't show the shape.

## Where the LLM is used, and where it isn't

- **Rules first.** `MessageParser` handles day words (today/kal/परसों/நாளை மறுநாள், weekdays, "6 baje"), slots, addresses, yes/no, STOP, abuse, discounts and RTO phrases in all 4 languages. It gets all 300 samples right and costs nothing.
- **LLM fallback (Gemini).** Only for messages the rules can't place. It gets masked text (no phone, name or digits) and must answer with one label from a fixed list. Address messages are never sent.
- **The LLM never writes to customers.** Replies come from reviewed templates, so a discount or refund promise is impossible.
- **Cost:** on the samples, ₹0 per rescue. With the LLM on, roughly 300 tokens per unclear message. At the configurable `LLM_COST_PER_1K_TOKENS_INR` (default ₹0.03), that is about ₹0.01 per call, far under Ritu's ₹10.

## Privacy (M6)

- Phone numbers are masked in the console (`******1521`) and never logged.
- Timeline and log entries for customer messages are masked (digits become `#`).
- LLM input: masked text only; addresses are never sent.
- `tms_api_key` from the test hook is held in memory, never returned and never logged.

## Trade-offs I made

| Choice | Why | Next step |
|---|---|---|
| Plain Java + Jackson, no Spring | Starts in under a second on free hosting, which matters because the free plan sleeps and the graders' tests hit a cold app. Nothing hidden to explain. | Move to Spring Boot if it grows. |
| In-memory store | 5-day pilot; a restart can't cause double writes because keys come from the data. | Postgres for chats, opt-outs and written keys. |
| Web chat instead of WhatsApp | WhatsApp needs an approved number and templates. | WhatsApp Cloud API adapter. Note: WhatsApp's 24-hour rule means the opening and reminder must be approved templates. |
| Fixed reply templates | Brand safety and predictable tests. | Let brands edit templates in `brands.json`. |
| One reminder after 30 min, handoff 60 min later | "One reminder. Then it comes to my team. We don't spam." | Tune from week-1 reply-time data. |
