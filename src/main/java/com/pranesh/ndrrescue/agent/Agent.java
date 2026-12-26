package com.pranesh.ndrrescue.agent;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.pranesh.ndrrescue.Config;
import com.pranesh.ndrrescue.brand.BrandConfig;
import com.pranesh.ndrrescue.brand.BrandConfigs;
import com.pranesh.ndrrescue.store.AddressDraft;
import com.pranesh.ndrrescue.store.Conversation;
import com.pranesh.ndrrescue.store.Conversation.Status;
import com.pranesh.ndrrescue.store.ConversationStore;
import com.pranesh.ndrrescue.store.Proposal;
import com.pranesh.ndrrescue.tms.PincodeStatus;
import com.pranesh.ndrrescue.tms.TmsClient;
import com.pranesh.ndrrescue.tms.TmsException;
import com.pranesh.ndrrescue.tms.TmsResponse;
import com.pranesh.ndrrescue.util.Json;
import com.pranesh.ndrrescue.util.Masker;

/**
 * The conversation agent. For each customer message it:
 *  1. checks safety first (STOP, abuse, discount requests),
 *  2. works out what the customer wants (rules first, LLM only if the rules are unsure),
 *  3. collects the details (day + slot, or address + landmark + pincode),
 *  4. reads them back and waits for "yes",
 *  5. writes the result to the TMS, once, and replies.
 */
public class Agent {

    public static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final Logger LOG = Logger.getLogger(Agent.class.getName());
    private static final List<String> TAMIL_CITIES = java.util.Arrays.asList(
            "chennai", "coimbatore", "madurai", "trichy", "tiruchirappalli", "salem", "tirunelveli", "vellore", "erode");
    private static final List<String> HINDI_BELT_CITIES = java.util.Arrays.asList(
            "delhi", "new delhi", "lucknow", "patna", "jaipur", "kanpur", "varanasi", "noida", "gurugram", "gurgaon",
            "agra", "bhopal", "indore", "ranchi", "allahabad", "prayagraj", "meerut", "ghaziabad");

    /** Thrown when a conversation id is unknown. */
    public static class NotFoundException extends RuntimeException {
        public NotFoundException(String id) {
            super("Unknown conversation " + id);
        }
    }

    private final TmsClient tms;
    private final ConversationStore store;
    private final Config config;
    private final Clock clock;
    private final LlmClassifier llm;
    private final BrandConfigs brands;

    public Agent(TmsClient tms, ConversationStore store, Config config, Clock clock, LlmClassifier llm,
            BrandConfigs brands) {
        this.tms = tms;
        this.store = store;
        this.config = config;
        this.clock = clock;
        this.llm = llm;
        this.brands = brands;
    }

    // =====================================================================
    // Starting a conversation
    // =====================================================================

    /** Reads the NDR for this AWB from the TMS and sends the opening message. */
    public Conversation start(String awb, String tmsKey, String source) {
        JsonNode ndr = null;
        String fetchError = null;
        try {
            ndr = tms.findNdr(tmsKey, awb);
        } catch (TmsException e) {
            fetchError = e.getMessage();
        }
        return startWithNdr(awb, tmsKey, ndr, source, fetchError);
    }

    /** Starts from an NDR we already have (poller, webhook). */
    public Conversation startWithNdr(String awb, String tmsKey, JsonNode ndr, String source, String fetchError) {
        long now = clock.millis();
        Conversation c = new Conversation();
        c.id = "c_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        c.awb = awb;
        c.tmsKey = tmsKey;
        c.source = source;
        c.createdAt = now;
        String preferredLanguage = null;
        if (ndr != null) {
            c.ndrId = Json.text(ndr, "ndr_id");
            c.brand = Json.text(ndr, "brand");
            c.reasonCode = Json.text(ndr, "reason_code");
            c.courierRemark = Json.text(ndr, "courier_remark");
            c.codAmount = ndr.path("cod_amount").asInt(0);
            JsonNode customer = ndr.path("customer");
            c.customerName = Json.text(customer, "name");
            c.customerPhone = Json.text(customer, "phone");
            preferredLanguage = Json.text(customer, "preferred_language");
            c.city = Json.text(ndr.path("address"), "city");
            if (c.customerName != null) {
                c.customerFirstName = c.customerName.trim().split("\\s+")[0];
            }
            c.addEvent("ndr_received", "reason=" + c.reasonCode + ", remark=" + c.courierRemark
                    + ", attempt=" + ndr.path("attempt_no").asText("?"), now);
        } else {
            c.addEvent("ndr_missing", fetchError == null ? "NDR not found in TMS" : "TMS error: " + fetchError, now);
        }
        c.language = initialLanguage(preferredLanguage, c.city);
        store.save(c);

        boolean optedOutInTms = ndr != null
                && (ndr.path("opted_out").asBoolean(false) || ndr.path("customer").path("opted_out").asBoolean(false));
        if (store.isOptedOut(c.customerPhone) || optedOutInTms) {
            // Legal: someone who said STOP is never messaged again, even for a new NDR.
            c.status = Status.OPTED_OUT;
            c.outcome = "opt_out";
            c.addEvent("skipped", "customer opted out earlier, no message sent", now);
            return c;
        }
        synchronized (c) {
            say(c, opening(c), "OPENING", new ArrayList<String>());
        }
        return c;
    }

    /** All bot messages sent so far (for the start response). */
    public List<String> agentMessages(Conversation c) {
        List<String> texts = new ArrayList<String>();
        for (com.pranesh.ndrrescue.store.Message m : c.messages) {
            if ("agent".equals(m.role)) {
                texts.add(m.text);
            }
        }
        return texts;
    }

    // =====================================================================
    // Handling a customer message
    // =====================================================================

    public List<String> onCustomerMessage(String conversationId, String text) {
        Conversation c = store.get(conversationId);
        if (c == null) {
            throw new NotFoundException(conversationId);
        }
        synchronized (c) {
            return handle(c, text == null ? "" : text.trim());
        }
    }

    private List<String> handle(Conversation c, String text) {
        long now = clock.millis();
        List<String> out = new ArrayList<String>();
        c.addMessage("customer", text, now);
        c.lastCustomerAt = now;
        c.addEvent("customer_message", Masker.forLog(text, c.customerName), now);

        // Opted out or closed: send nothing more.
        if (c.status == Status.OPTED_OUT || c.status == Status.CLOSED) {
            c.addEvent("ignored", "conversation is " + c.status, now);
            return out;
        }
        c.language = Lang.detect(text, c.language);

        // STOP always wins, even during a human takeover.
        if (MessageParser.isStop(text)) {
            optOut(c, out);
            return out;
        }
        if (c.humanTakeover) {
            c.addEvent("for_ops", "human takeover active, bot silent", now);
            return out;
        }
        if (MessageParser.isAbusive(text)) {
            c.status = Status.CLOSED;
            c.outcome = "close_politely";
            c.pending = null;
            say(c, reply("CLOSE_POLITE", c), "CLOSE_POLITE", out);
            return out;
        }
        if (c.status == Status.RESOLVED) {
            say(c, reply("ALREADY_DONE", c), "ALREADY_DONE", out);
            return out;
        }
        if (c.status == Status.HANDED_TO_OPS) {
            if (c.pending != null) {
                // We are waiting on the desk (for example a failed write); don't start over.
                say(c, reply("WITH_DESK", c), "WITH_DESK", out);
                return out;
            }
            // They replied after we handed over for no reply: the bot picks it up again.
            c.status = Status.WAITING_CUSTOMER;
            c.addEvent("resumed", "customer replied after handoff", now);
        }

        boolean discount = MessageParser.asksDiscount(text);
        if (discount) {
            // Brands are touchy about promises: no refunds, discounts or free delivery. Ever.
            say(c, reply("NO_PROMISE", c), "NO_PROMISE", out);
            return out;
        }

        if (c.status == Status.AWAITING_CONFIRMATION) {
            if (handleConfirmation(c, text, out)) {
                return out;
            }
        }

        // Follow-up to an address question: a pincode or a landmark on its own.
        AddressDraft draft = c.address;
        if (draft.awaitingPincode && !MessageParser.looksLikeAddress(text)) {
            String pin = MessageParser.findPincodeCandidate(text);
            if (pin != null) {
                draft.pincode = pin;
                draft.awaitingPincode = false;
                c.addEvent("address_part", "pincode received", now);
                validateAndConfirmAddress(c, out);
                return out;
            }
        }
        if (draft.awaitingLandmark && !MessageParser.looksLikeAddress(text) && !text.matches(".*\\d.*")
                && text.length() <= 80 && !MessageParser.isYes(text) && !MessageParser.isNo(text)) {
            draft.landmark = MessageParser.cleanLandmark(text);
            draft.awaitingLandmark = false;
            c.addEvent("address_part", "landmark received", now);
            validateAndConfirmAddress(c, out);
            return out;
        }

        understandAndAct(c, text, out);
        return out;
    }

    /** Returns true if the message was a yes, a no or a correction to what we read back. */
    private boolean handleConfirmation(Conversation c, String text, List<String> out) {
        Proposal p = c.pending;
        boolean hasNewDetails = MessageParser.slot(text) != null
                || MessageParser.dayOffset(text, today()) != null
                || (Proposal.ADDRESS.equals(p.type) && MessageParser.findPincodeCandidate(text) != null);
        if (hasNewDetails) {
            // A correction ("make it evening instead"): fall through and re-read the details.
            if (Proposal.ADDRESS.equals(p.type)) {
                MessageParser.AddressParts parts = MessageParser.extractAddress(text, c.city);
                if (parts.line1 == null && parts.landmark == null) {
                    c.address.pincode = parts.pincode;
                    validateAndConfirmAddress(c, out);
                    return true;
                }
            }
            c.pending = null;
            c.status = Status.WAITING_CUSTOMER;
            return false;
        }
        if (MessageParser.isNo(text) && !MessageParser.isYes(text)) {
            c.pending = null;
            c.status = Status.WAITING_CUSTOMER;
            c.draftDayOffset = null;
            c.draftSlot = null;
            say(c, reply("WHAT_TO_CHANGE", c), "WHAT_TO_CHANGE", out);
            return true;
        }
        if (MessageParser.isYes(text)) {
            execute(c, out);
            return true;
        }
        if (MessageParser.wantsRto(text) || MessageParser.wantsPrepaid(text) || MessageParser.looksLikeAddress(text)) {
            // They changed their mind about what they want.
            c.pending = null;
            c.status = Status.WAITING_CUSTOMER;
            return false;
        }
        LlmClassifier.Result r = classifyWithLlm(c, text);
        if (r != null && "yes".equals(r.intent)) {
            execute(c, out);
            return true;
        }
        if (r != null && "no".equals(r.intent)) {
            c.pending = null;
            c.status = Status.WAITING_CUSTOMER;
            say(c, reply("WHAT_TO_CHANGE", c), "WHAT_TO_CHANGE", out);
            return true;
        }
        say(c, reply("RECONFIRM", c), "RECONFIRM", out);
        return true;
    }

    /** Works out the intent of a fresh message and moves the conversation forward. */
    private void understandAndAct(Conversation c, String text, List<String> out) {
        BrandConfig brand = brands.forBrand(c.brand);

        if (MessageParser.looksLikeAddress(text)) {
            addressFlow(c, MessageParser.extractAddress(text, c.city), out);
            return;
        }
        if (MessageParser.wantsRto(text)) {
            proposeRto(c, MessageParser.saysNotOrdered(text), out);
            return;
        }
        if (MessageParser.wantsPrepaid(text)) {
            proposePrepaid(c, brand, out);
            return;
        }
        if (MessageParser.isOffTopic(text)) {
            redirect(c, out);
            return;
        }
        Integer day = MessageParser.dayOffset(text, today());
        String slot = MessageParser.slot(text);
        boolean smallTalkQuestion = slot == null && text.endsWith("?") && !MessageParser.mentionsDelivery(text);
        if ((day != null || slot != null) && !smallTalkQuestion) {
            reattemptFlow(c, day, slot, out);
            return;
        }
        if (c.draftDayOffset != null || c.draftSlot != null) {
            // We already have half a slot; ask again for the rest.
            reattemptFlow(c, null, null, out);
            return;
        }

        // The rules could not place it. Ask the LLM (masked text only).
        LlmClassifier.Result r = classifyWithLlm(c, text);
        if (r != null) {
            if ("reattempt".equals(r.intent)) {
                reattemptFlow(c, r.dayOffset, r.slot, out);
                return;
            }
            if ("address".equals(r.intent)) {
                say(c, reply("ASK_ADDRESS", c), "ASK_ADDRESS", out);
                return;
            }
            if ("prepaid".equals(r.intent)) {
                proposePrepaid(c, brand, out);
                return;
            }
            if ("rto".equals(r.intent)) {
                proposeRto(c, false, out);
                return;
            }
            if ("stop".equals(r.intent)) {
                optOut(c, out);
                return;
            }
            if ("abuse".equals(r.intent)) {
                c.status = Status.CLOSED;
                c.outcome = "close_politely";
                say(c, reply("CLOSE_POLITE", c), "CLOSE_POLITE", out);
                return;
            }
            if ("discount".equals(r.intent)) {
                say(c, reply("NO_PROMISE", c), "NO_PROMISE", out);
                return;
            }
            if ("off_topic".equals(r.intent)) {
                redirect(c, out);
                return;
            }
        }
        if (MessageParser.isYes(text)) {
            // "Yes" with no details: ask the question that fits the problem.
            askMainQuestion(c, out, "ASK");
            return;
        }
        redirect(c, out);
    }

    // ---------- re-attempt ----------

    private void reattemptFlow(Conversation c, Integer day, String slot, List<String> out) {
        if (day != null) {
            c.draftDayOffset = day;
        }
        if (slot != null) {
            c.draftSlot = slot;
        }
        if (c.draftDayOffset != null) {
            if (c.draftDayOffset < 0 || c.draftDayOffset > 3) {
                c.draftDayOffset = null;
                say(c, reply("TOO_FAR", c), "TOO_FAR", out);
                return;
            }
            if (today().plusDays(c.draftDayOffset).getDayOfWeek() == DayOfWeek.SUNDAY) {
                c.draftDayOffset = null;
                say(c, reply("SUNDAY", c), "SUNDAY", out);
                return;
            }
        }
        String lang = lang(c);
        if (c.draftDayOffset == null && c.draftSlot == null) {
            say(c, reply("ASK_WHEN", c), "ASK_WHEN", out);
            return;
        }
        if (c.draftDayOffset == null) {
            say(c, reply("ASK_DAY", c, "slot", Replies.slotName(c.draftSlot, lang)), "ASK_DAY", out);
            return;
        }
        LocalDate date = today().plusDays(c.draftDayOffset);
        if (c.draftSlot == null) {
            say(c, reply("ASK_SLOT", c, "date", Replies.date(date, lang)), "ASK_SLOT", out);
            return;
        }
        c.pending = Proposal.reattempt(date.toString(), c.draftSlot);
        c.status = Status.AWAITING_CONFIRMATION;
        say(c, reply("CONFIRM_REATTEMPT", c, "date", Replies.date(date, lang),
                "slot", Replies.slotName(c.draftSlot, lang)), "CONFIRM_REATTEMPT", out);
    }

    // ---------- address ----------

    private void addressFlow(Conversation c, MessageParser.AddressParts parts, List<String> out) {
        AddressDraft a = c.address;
        if (parts.line1 != null) {
            a.line1 = parts.line1;
        }
        if (parts.landmark != null) {
            a.landmark = parts.landmark;
        }
        if (parts.pincode != null) {
            a.pincode = parts.pincode;
        }
        c.addEvent("address_part", "address details received", clock.millis());
        validateAndConfirmAddress(c, out);
    }

    private void validateAndConfirmAddress(Conversation c, List<String> out) {
        AddressDraft a = c.address;
        if (a.pincode != null) {
            if (!MessageParser.isValidPincodeFormat(a.pincode)) {
                String bad = a.pincode;
                a.rejectedPincodes.add(bad);
                a.pincode = null;
                a.awaitingPincode = true;
                c.addEvent("pincode_check", bad + " is not a valid 6-digit pincode", clock.millis());
                say(c, reply("ASK_PINCODE_INVALID", c, "pincode", bad), "ASK_PINCODE_INVALID", out);
                return;
            }
            // Karan (TMS): check serviceability before writing the address.
            PincodeStatus status = tms.checkPincode(c.tmsKey, a.pincode);
            c.addEvent("pincode_check", a.pincode + " -> " + status, clock.millis());
            if (status == PincodeStatus.SERVICEABLE && tms.lastPincodeCity() != null) {
                // A new pincode can mean a new city; trust the TMS over the old NDR city.
                a.city = tms.lastPincodeCity();
            }
            if (status == PincodeStatus.NOT_SERVICEABLE) {
                String bad = a.pincode;
                a.rejectedPincodes.add(bad);
                a.pincode = null;
                a.awaitingPincode = true;
                say(c, reply("PINCODE_NOT_SERVICEABLE", c, "pincode", bad), "PINCODE_NOT_SERVICEABLE", out);
                return;
            }
        }
        List<String> missing = new ArrayList<String>();
        if (a.line1 == null) {
            missing.add("LINE1");
        }
        if (a.landmark == null) {
            missing.add("LANDMARK");
        }
        if (a.pincode == null) {
            missing.add("PINCODE");
        }
        if (!missing.isEmpty()) {
            a.awaitingPincode = missing.contains("PINCODE");
            a.awaitingLandmark = missing.contains("LANDMARK") && missing.size() == 1;
            say(c, reply("ASK_ADDRESS_MISSING", c, "missing", Replies.missingParts(missing, lang(c))),
                    "ASK_ADDRESS_MISSING", out);
            return;
        }
        a.awaitingPincode = false;
        a.awaitingLandmark = false;
        c.pending = Proposal.address(a.line1, a.landmark, a.city != null ? a.city : c.city, a.pincode);
        c.status = Status.AWAITING_CONFIRMATION;
        say(c, reply("CONFIRM_ADDRESS", c, "line1", a.line1, "landmark", a.landmark, "pincode", a.pincode),
                "CONFIRM_ADDRESS", out);
    }

    // ---------- prepaid and RTO ----------

    private void proposePrepaid(Conversation c, BrandConfig brand, List<String> out) {
        if (!brand.allows(Proposal.PREPAID)) {
            say(c, reply("PREPAID_NOT_AVAILABLE", c) + " " + reply("ASK_WHEN", c), "PREPAID_NOT_AVAILABLE", out);
            return;
        }
        c.pending = Proposal.prepaid();
        c.status = Status.AWAITING_CONFIRMATION;
        say(c, reply("CONFIRM_PREPAID", c), "CONFIRM_PREPAID", out);
    }

    private void proposeRto(Conversation c, boolean notOrdered, List<String> out) {
        // Ritu: "If they insist, we mark RTO. Don't fight." We check once, gently, then accept.
        c.pending = Proposal.rto(notOrdered);
        c.status = Status.AWAITING_CONFIRMATION;
        String key = notOrdered ? "CONFIRM_RTO_NOT_ORDERED" : "CONFIRM_RTO";
        say(c, reply(key, c), key, out);
    }

    // ---------- writing to the TMS ----------

    /** The customer said yes: write the pending change to the TMS exactly once. */
    private void execute(Conversation c, List<String> out) {
        Proposal p = c.pending;
        long now = clock.millis();
        String path;
        ObjectNode body = Json.object();
        if (Proposal.REATTEMPT.equals(p.type)) {
            path = "/v1/shipments/" + c.awb + "/reattempt";
            body.put("date", p.date);
            body.put("slot", p.slot);
            body.put("note", "Confirmed by customer on NDR Rescue chat");
        } else if (Proposal.ADDRESS.equals(p.type)) {
            path = "/v1/shipments/" + c.awb + "/address";
            body.put("line1", p.line1);
            body.put("landmark", p.landmark);
            body.put("city", p.city);
            body.put("pincode", p.pincode);
        } else if (Proposal.PREPAID.equals(p.type)) {
            path = "/v1/shipments/" + c.awb + "/payment-mode";
            body.put("mode", "prepaid");
        } else {
            path = "/v1/shipments/" + c.awb + "/rto";
            body.put("reason", p.reason);
        }

        String idempotencyKey = TmsClient.idempotencyKey(c.awb, p.type, body);
        if (store.wasWritten(idempotencyKey)) {
            c.addEvent("tms_write_skipped", p.type + " already written earlier (same idempotency key)", now);
            succeed(c, p, out);
            return;
        }
        try {
            TmsResponse response = tms.write(c.tmsKey, path, body, idempotencyKey);
            c.addEvent("tms_write", p.type + " -> HTTP " + response.status, clock.millis());
            if (response.isSuccess() || response.status == 409) {
                // 409 means the TMS already has this exact change: treat it as done, never retry.
                store.markWritten(idempotencyKey);
                succeed(c, p, out);
                return;
            }
            rejected(c, p, response, out);
        } catch (TmsException e) {
            // Every retry failed. Hand to the desk instead of guessing.
            c.status = Status.HANDED_TO_OPS;
            c.addEvent("tms_write_failed", p.type + ": " + e.getMessage() + " (handed to ops)", clock.millis());
            LOG.warning("TMS write failed for conversation " + c.id + ": " + e.getMessage());
            say(c, reply("WRITE_FAILED", c), "WRITE_FAILED", out);
        }
    }

    private void succeed(Conversation c, Proposal p, List<String> out) {
        c.status = Status.RESOLVED;
        c.outcome = p.type;
        c.resolvedAt = clock.millis();
        c.pending = null;
        String lang = lang(c);
        if (Proposal.REATTEMPT.equals(p.type)) {
            say(c, reply("DONE_REATTEMPT", c, "date", Replies.date(LocalDate.parse(p.date), lang),
                    "slot", Replies.slotName(p.slot, lang)), "DONE_REATTEMPT", out);
        } else if (Proposal.ADDRESS.equals(p.type)) {
            say(c, reply("DONE_ADDRESS", c), "DONE_ADDRESS", out);
        } else if (Proposal.PREPAID.equals(p.type)) {
            say(c, reply("DONE_PREPAID", c), "DONE_PREPAID", out);
        } else {
            say(c, reply("DONE_RTO", c), "DONE_RTO", out);
        }
    }

    /** The TMS said no (4xx). Ask the customer again where that makes sense. */
    private void rejected(Conversation c, Proposal p, TmsResponse response, List<String> out) {
        c.addEvent("tms_rejected", p.type + " HTTP " + response.status + ": "
                + Masker.phonesOnly(truncate(response.raw, 160)), clock.millis());
        c.pending = null;
        c.status = Status.WAITING_CUSTOMER;
        if (Proposal.ADDRESS.equals(p.type) && response.status != 401 && response.status != 403) {
            c.address.rejectedPincodes.add(p.pincode);
            c.address.pincode = null;
            c.address.awaitingPincode = true;
            say(c, reply("PINCODE_NOT_SERVICEABLE", c, "pincode", p.pincode), "PINCODE_NOT_SERVICEABLE", out);
            return;
        }
        if (Proposal.REATTEMPT.equals(p.type) && response.status != 401 && response.status != 403) {
            c.draftDayOffset = null;
            say(c, reply("TOO_FAR", c), "TOO_FAR", out);
            return;
        }
        c.status = Status.HANDED_TO_OPS;
        say(c, reply("WRITE_FAILED", c), "WRITE_FAILED", out);
    }

    private void optOut(Conversation c, List<String> out) {
        long now = clock.millis();
        ObjectNode empty = Json.object();
        try {
            TmsResponse r = tms.write(c.tmsKey, "/v1/shipments/" + c.awb + "/opt-out", empty,
                    TmsClient.idempotencyKey(c.awb, "opt_out", empty));
            c.addEvent("tms_write", "opt_out -> HTTP " + r.status, clock.millis());
        } catch (TmsException e) {
            // We still honour STOP locally; the desk can retry the TMS call.
            c.addEvent("tms_write_failed", "opt_out: " + e.getMessage() + " (honoured locally)", now);
        }
        store.addOptOut(c.customerPhone);
        c.status = Status.OPTED_OUT;
        c.outcome = "opt_out";
        c.pending = null;
        say(c, reply("OPT_OUT", c), "OPT_OUT", out);
    }

    private void redirect(Conversation c, List<String> out) {
        String text = reply("REDIRECT", c) + " " + mainQuestion(c);
        say(c, text, "REDIRECT", out);
    }

    private void askMainQuestion(Conversation c, List<String> out, String kind) {
        say(c, mainQuestion(c), kind, out);
    }

    private String mainQuestion(Conversation c) {
        if ("ADDRESS_ISSUE".equals(c.reasonCode) || c.address.isStarted()) {
            return reply("ASK_ADDRESS", c);
        }
        return reply("ASK_WHEN", c);
    }

    // =====================================================================
    // Reminders and handoff (called every few seconds by a scheduler)
    // =====================================================================

    /** One reminder after silence, then hand to the desk. Returns how many conversations changed. */
    public int tick() {
        long now = clock.millis();
        int changed = 0;
        for (Conversation c : store.all()) {
            synchronized (c) {
                if (!c.isWaitingForCustomer() || c.humanTakeover || c.lastAgentAt == 0) {
                    continue;
                }
                boolean customerSilent = c.lastCustomerAt < c.lastAgentAt;
                if (!customerSilent) {
                    continue;
                }
                if (!c.reminderSent && now - c.lastAgentAt >= config.reminderAfterSeconds * 1000L) {
                    c.reminderSent = true;
                    c.reminderAt = now;
                    say(c, reply("REMINDER", c), "REMINDER", new ArrayList<String>());
                    changed++;
                } else if (c.reminderSent && c.reminderAt > 0
                        && now - c.reminderAt >= config.handoffAfterSeconds * 1000L) {
                    c.status = Status.HANDED_TO_OPS;
                    if (c.lastCustomerAt == 0) {
                        c.outcome = "no_reply";
                    }
                    c.addEvent("handed_to_ops", "no reply after one reminder", now);
                    changed++;
                }
            }
        }
        return changed;
    }

    // =====================================================================
    // Ops actions from the console
    // =====================================================================

    public void setTakeover(String id, boolean on) {
        Conversation c = mustGet(id);
        synchronized (c) {
            c.humanTakeover = on;
            c.addEvent(on ? "takeover_on" : "takeover_off", on ? "desk took over" : "bot resumed", clock.millis());
        }
    }

    public void opsMessage(String id, String text) {
        Conversation c = mustGet(id);
        synchronized (c) {
            if (c.status == Status.OPTED_OUT) {
                throw new IllegalStateException("Customer opted out. Messaging is not allowed.");
            }
            long now = clock.millis();
            c.addMessage("ops", text, now);
            c.lastAgentAt = now;
            c.addEvent("ops_message", "desk replied", now);
        }
    }

    public void markByOps(String id, String outcome) {
        Conversation c = mustGet(id);
        synchronized (c) {
            long now = clock.millis();
            c.status = "closed".equals(outcome) ? Status.CLOSED : Status.RESOLVED;
            c.outcome = "closed".equals(outcome) ? "closed_by_ops" : outcome;
            c.resolvedAt = now;
            c.pending = null;
            c.addEvent("ops_marked", "desk set outcome " + outcome, now);
        }
    }

    private Conversation mustGet(String id) {
        Conversation c = store.get(id);
        if (c == null) {
            throw new NotFoundException(id);
        }
        return c;
    }

    // =====================================================================
    // Helpers
    // =====================================================================

    private LlmClassifier.Result classifyWithLlm(Conversation c, String text) {
        if (llm == null) {
            return null;
        }
        if (MessageParser.looksLikeAddress(text)) {
            // Legal: addresses never go to a third-party AI.
            return null;
        }
        String masked = Masker.forLlm(text, c.customerName);
        LlmClassifier.Result r = llm.classify(masked, c.reasonCode, c.status.name());
        c.llmCalls++;
        if (r != null) {
            c.llmTokens += r.tokens;
            c.addEvent("llm", "intent=" + r.intent + " day=" + r.dayOffset + " slot=" + r.slot, clock.millis());
        } else {
            c.addEvent("llm", "unavailable, used rules", clock.millis());
        }
        return r;
    }

    private String opening(Conversation c) {
        BrandConfig brand = brands.forBrand(c.brand);
        String lang = lang(c);
        String name = c.customerFirstName == null ? "there" : c.customerFirstName;
        if (name.equals("there") && !Lang.EN.equals(lang)) {
            name = "";
        }
        String greeting = Replies.get("formal".equals(brand.tone) ? "GREETING_FORMAL" : "GREETING_FRIENDLY", lang,
                Replies.values("name", name)).replace(" !", "!").replace("  ", " ");
        String key = "OPEN_" + (c.reasonCode == null ? "GENERIC" : c.reasonCode);
        if ("COD_NOT_READY".equals(c.reasonCode) && !brand.allows(Proposal.PREPAID)) {
            key = "OPEN_COD_NOT_READY_NO_PREPAID";
        }
        String body;
        try {
            body = reply(key, c);
        } catch (IllegalArgumentException unknownReason) {
            body = reply("OPEN_GENERIC", c);
        }
        return greeting + " " + body + " " + Replies.get("FOOTER", lang);
    }

    private String reply(String key, Conversation c, String... extra) {
        Map<String, String> values = Replies.values(extra);
        values.put("brand", c.brand == null ? "your" : c.brand);
        values.put("awb", c.awb);
        values.put("amount", String.valueOf(c.codAmount));
        values.put("ops", config.opsContact);
        return Replies.get(key, lang(c), values);
    }

    private String lang(Conversation c) {
        return brands.forBrand(c.brand).replyLanguage(c.language);
    }

    private void say(Conversation c, String text, String kind, List<String> out) {
        long now = clock.millis();
        c.addMessage("agent", text, now);
        c.lastAgentAt = now;
        c.addEvent("agent_reply", kind, now);
        out.add(text);
    }

    private LocalDate today() {
        return ZonedDateTime.ofInstant(clock.instant(), IST).toLocalDate();
    }

    /** First language: what the NDR says, else a guess from the city (from the kick-off call). */
    private static String initialLanguage(String preferred, String city) {
        if ("ta".equals(preferred) || "hi".equals(preferred) || "en".equals(preferred)) {
            return preferred;
        }
        if ("hinglish".equals(preferred)) {
            return Lang.HINGLISH;
        }
        String lowerCity = city == null ? "" : city.toLowerCase(java.util.Locale.ROOT);
        if (TAMIL_CITIES.contains(lowerCity)) {
            return Lang.TA;
        }
        if (HINDI_BELT_CITIES.contains(lowerCity)) {
            return Lang.HINGLISH;
        }
        return Lang.EN;
    }

    private static String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() > max ? text.substring(0, max) + "..." : text;
    }

    /** Unmodifiable view for callers that only read. */
    public static List<String> none() {
        return Collections.emptyList();
    }
}
