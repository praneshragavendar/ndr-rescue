# Discovery note: Dellivery NDR Rescue pilot

**Client:** Ritu Malhotra (Head of Last-Mile Ops). **TMS:** Karan. **NDR desk lead:** Fatima. **Placement:** 5 days.

## Users

| Who | What they need from this |
|---|---|
| COD customers whose delivery failed | A quick, simple way to fix it in their own language (English, Hinglish, Hindi, Tamil), without a phone call |
| NDR desk (40 people, Gurugram) | See every conversation, jump in when the bot can't help, stop cold-calling from a spreadsheet |
| Ritu (ops head) | Fewer returns (RTO), proof it works, cost per rescued shipment |
| Brands (2,000 D2C) | Lower RTO, and no promises made in their name |
| TMS team (Karan) | No extra load beyond 30 req/min per key, and never a double re-attempt |

## Today's process

1. The courier marks an NDR in the TMS (5 reasons: not reachable, address issue, asked to come later, refused, COD not ready).
2. The desk works a spreadsheet and calls customers. They reach about 35%, often after the shipment is already marked for return.
3. Every RTO costs the brand ₹150 to ₹200 in two-way freight. Pilot brands run at 31% RTO, and brands are leaving over it.

## What the pilot does

Every new NDR (from polling, plus the webhook) starts a chat in the customer's likely language. The bot works out what went wrong, collects a fix, reads it back, and writes it to the TMS only after the customer says yes. If the customer doesn't reply, the bot sends one reminder, then hands the chat to the desk. The desk sees everything in a console and can take over any chat.

## Success metrics

| Metric | Today | 4-week target | Where it comes from |
|---|---|---|---|
| RTO rate, pilot brands | 31% | below 24% | TMS shipment status, pilot vs non-pilot brands |
| Re-attempt success (delivered after a bot-booked re-attempt) | not tracked | above 70% | TMS status after the re-attempt date |
| Median time from NDR to resolution | hours to days | under 2 hours | console metric |
| NDRs contacted within 30 minutes | ~0% | above 95% | first-message time minus NDR time |
| Cost per rescued shipment | desk time | under ₹10 | console metric (LLM + messaging cost) |
| **Guardrails (must stay at zero)** | | | |
| Double re-attempts | | 0 | idempotency keys; TMS write log |
| Messages sent after STOP | | 0 | opt-out list; tests |
| Refund or discount promises | | 0 | replies are fixed templates |

## Scope

**In:** all 5 NDR reasons; re-attempt (today to +3 days, no Sundays, 3 slots); address fix with landmark and a pincode check before writing; switch to prepaid (the TMS sends the link); RTO when the customer insists (checked once, gently); STOP opt-out; one reminder, then handoff; ops console with filters, chat view, takeover and metrics; per-brand tone, allowed actions and languages; an eval harness on the 300 sample chats.

**Not in (and why):**
- The real WhatsApp Business API. It needs an approved number and message templates, which takes longer than 5 days. The web chat has the same flow, and swapping the channel is one adapter.
- Voice calls for non-responders: a bonus item, left for later.
- Refunds, discounts, free delivery: forbidden by the brief.
- A database. Chats live in memory for the pilot. A restart loses chat history, but it can never cause a double write.
- Console login: a shared token for now, SSO later.

## Risks and how they are handled

| Risk | Mitigation |
|---|---|
| Double re-attempt (couriers get penalised) | Every write carries an `Idempotency-Key` derived from shipment + action + details, so retries, a second "yes" or a restart all reuse the same key. We also keep a local record of accepted writes. |
| TMS down, slow, 500s, lost responses | Rate limiter (30/min per key), retries with exponential backoff and jitter, Retry-After on 429. If all retries fail, the chat goes to the desk with a clear message instead of guessing. |
| Bot misunderstands and books the wrong slot | Every write is read back to the customer and needs a "yes". Rules come first and are tested on all 300 samples. The desk can take over any chat. |
| Personal data reaching a third-party AI (legal) | The LLM is optional and only sees masked text: no phone, name or digits. Address messages never go to it. Logs are masked too. |
| Bot promises something (brand risk) | All replies are fixed, reviewed templates in 4 languages. The LLM only picks a label and never writes customer text. |
| "I never ordered this" may be a family member's order | We mention that once, then accept RTO if they confirm ("don't fight"). |
| Wrong or unserved pincode | Format check plus the TMS pincode endpoint before writing; the customer is asked again. A rejected pincode is never written. |
| Webhook drops events | Poll the paginated feed as well; one "seen" set stops duplicates. |

## Week 1 of a real rollout: what I would measure

Every day, per brand and language: contacted within 30 minutes, reply rate, outcome mix (re-attempt, address, prepaid, RTO, desk), handoff rate, TMS retries and failures. Each day the desk reviews 20 random chats for wrong outcomes; any wrong reschedule gets a root cause the same day. Week-on-week: RTO rate against matched non-pilot brands, and whether bot-booked re-attempts actually get delivered.

## Open questions for Dellivery

1. Should a customer be able to change a booked re-attempt? Today the bot sends those to the desk.
2. Does the TMS return the city for a pincode? The bot uses it if it is there.
3. Is a same-day re-attempt possible if the customer replies after the courier's last run?
