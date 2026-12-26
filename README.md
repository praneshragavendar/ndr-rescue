# NDR Rescue

An AI agent for Dellivery that saves failed cash-on-delivery shipments. When a delivery fails (an NDR), it chats with the customer in English, Hinglish, Hindi or Tamil and fixes the problem: a new slot, a corrected address, or online payment. It writes the result back to the TMS exactly once, even when the TMS fails, and gives the NDR desk a live console to watch and take over.

- **Live:** https://ndr-rescue-mlve.onrender.com (console at /console)
- **Design:** [ARCHITECTURE.md](ARCHITECTURE.md)
- **Discovery note:** [docs/discovery.md](docs/discovery.md)
- **Eval on the 300 sample chats:** [docs/eval-results.md](docs/eval-results.md). 300/300 correct with 20% TMS failures and 20% lost responses, 0 double writes.

## Feature status

| Requirement | Status | Where |
|---|---|---|
| M1 Discovery note | ✅ Done | `docs/discovery.md` |
| M2 TMS client: retries + backoff, rate limit, pagination, idempotent writes | ✅ Done, tested live | `tms/TmsClient.java`, `tms/RateLimiter.java` |
| M3 Conversation agent: per-reason opening, 4 languages, structured outcome, read-back, one reminder, polite close | ✅ Done, tested live | `agent/Agent.java`, `agent/MessageParser.java`, `agent/Replies.java` |
| M4 Write-back + per-shipment timeline | ✅ Done, tested live (re-attempt, address) | `Agent.execute`, `Conversation.events`, console "TMS shipment" |
| M5 Ops console: live list, filters, chat view, takeover, metrics | ✅ Done | `/console` |
| M6 Safety: PII masking, no promises, STOP | ✅ Done | `util/Masker.java`, fixed templates, `Agent.optOut` |
| G1 Eval harness + ₹ cost per rescue | ✅ Done | `eval/EvalRunner.java`, console "Cost / rescue" |
| G2 Per-brand tone, allowed actions, languages | ✅ Done | `src/main/resources/brands.json` |
| Bonus: replies in Tamil and Hindi script | ✅ Done | `Replies.java` |
| Bonus: pincode serviceability check | ✅ Done, tested live | `TmsClient.checkPincode` |
| Bonus: outbound voice call | ❌ Not done (scoped out) | |
| Webhook intake | ⚠️ Endpoint ready (`/webhooks/tms`); polling is the main path | `ops/NdrIntake.java` |
| Persistent storage | ⚠️ In memory for the pilot; a restart clears chat history (never causes double writes) | `store/ConversationStore.java` |

## Test logins

None needed. The ops console (`/console`) and the customer chat (`/chat/{id}`) are open, so testers can use them directly. To protect the console in a real rollout, set `CONSOLE_TOKEN`. In the console, "Customer view" opens any chat from the customer's side.

## Run it locally (no keys needed)

Needs Java 17+ and Maven. Settings are listed in `.env.example`.

```bash
mvn package
java -jar target/ndr-rescue.jar --fake-tms data/ndr_events.jsonl
```

This starts a local fake TMS seeded with the pilot pack. Open http://localhost:8080/console: the poller starts a few chats, and "Customer view" opens the customer's side.

## Run against the real TMS sandbox

```bash
# 1. Get a sandbox key
curl -X POST https://d2fx6o52qv8n2b.cloudfront.net/v1/sandbox/tenants \
     -H "Content-Type: application/json" -d '{"name":"ndr-rescue"}'

# 2. Run
export TMS_API_KEY=<key from step 1>
export EVAL_HOOKS_ENABLED=true
java -jar target/ndr-rescue.jar
```

## Settings

| Variable | Default | Meaning |
|---|---|---|
| `PORT` | 8080 | HTTP port |
| `EVAL_HOOKS_ENABLED` | false | Turns on `/api/eval/...` for the contest tests |
| `TMS_BASE_URL` | sandbox URL | TMS address |
| `TMS_API_KEY` | none | Our own key, for polling, the webhook and console demo NDRs |
| `GEMINI_API_KEY` | none | Turns on the LLM fallback for messages the rules can't place |
| `LLM_MODEL` | gemini-2.5-flash | Gemini model name (the live app uses `gemini-3.5-flash-lite`, which is on the free tier) |
| `REMINDER_AFTER_SECONDS` | 1800 | Silence before the one reminder |
| `HANDOFF_AFTER_SECONDS` | 3600 | Silence after the reminder before the desk takes it |
| `POLL_ENABLED` / `POLL_SECONDS` / `POLL_MAX_NEW` | true / 120 / 25 | NDR feed polling |
| `CONSOLE_TOKEN` | none | If set, the console asks for it |
| `OPS_CONTACT` | the Dellivery help desk | Shown when a chat is closed politely |
| `LLM_COST_PER_1K_TOKENS_INR` | 0.03 | For the cost-per-rescue metric |

## Test hooks (used by the contest's automated tests)

```bash
curl -X POST $APP/api/eval/conversations -H "Content-Type: application/json" \
     -d '{"awb":"<AWB>","tms_api_key":"<key>"}'
# -> {"conversation_id":"c_...","messages":[{"text":"Hi ..."}]}

curl -X POST $APP/api/eval/conversations/<id>/messages -H "Content-Type: application/json" \
     -d '{"text":"kal shaam ko bhej do"}'
# -> {"messages":[{"text":"Confirm kar dijiye: ..."}]}  (returned after any TMS write-back)
```

## Tests and eval

```bash
mvn test                      # 36 tests: parser, masking, TMS client, agent flows, HTTP hooks
java -cp target/ndr-rescue.jar com.pranesh.ndrrescue.eval.EvalRunner \
     data/sample_conversations.jsonl --fail 0.2 --lose 0.2 --out docs/eval-results.md
```

## Deploy (Render, free)

1. Push this repo to GitHub (public).
2. On Render: New > Blueprint > pick the repo (it reads `render.yaml`), or New > Web Service > Docker.
3. Set `TMS_API_KEY` (and `GEMINI_API_KEY` if you have one). `EVAL_HOOKS_ENABLED=true` is already in the blueprint.
4. Check `https://<app>.onrender.com/health`.
5. The free plan sleeps after 15 minutes idle. A free uptime monitor hitting `/health` every 5 minutes keeps it awake until 31 Jan.

## AI usage log

- **Claude (Anthropic)** helped write the code, tests and docs from my requirements and the pilot pack, and helped plan the design (rules first, LLM fallback, idempotency keys).
- **What I did:** made the scoping and stack decisions (Java for the integration code, voice calls left out), reviewed the code, deployed it on Render with Docker, and tested it end to end against the real TMS sandbox: re-attempt (including the Sunday rule), address update with the pincode check, and the Gemini fallback. I fixed the issues that only showed up in deployment: a HEAD request that crashed the response, and a typo in the health-check path that kept the deploy from going live.
- **Where AI helped, step by step:**
  1. Reading the pilot pack: summarising the brief and kick-off call into requirements.
  2. Design: the rules-first + LLM-fallback approach and the idempotency-key scheme, which I reviewed and accepted.
  3. Code and tests: Claude generated the Java code, the fake TMS and the 36 tests; I ran them and the 300-chat eval.
  4. Deployment fixes: diagnosing the HEAD-request error and the health-check typo from the Render logs.
  5. Docs: README, ARCHITECTURE and the discovery note, which I edited.
- **In the product:** an LLM (Gemini) is used only as a fallback to label messages the rules can't understand. It sees masked text and never writes customer messages.
