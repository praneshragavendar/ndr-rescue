package com.pranesh.ndrrescue;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.pranesh.ndrrescue.agent.Agent;
import com.pranesh.ndrrescue.agent.LlmClassifier;
import com.pranesh.ndrrescue.brand.BrandConfigs;
import com.pranesh.ndrrescue.sim.FakeTms;
import com.pranesh.ndrrescue.store.Conversation;
import com.pranesh.ndrrescue.store.ConversationStore;
import com.pranesh.ndrrescue.tms.TmsClient;
import com.pranesh.ndrrescue.util.Json;
import com.pranesh.ndrrescue.util.MutableClock;

/** End-to-end flows through the agent against the fake TMS, including phrasings not in the samples. */
public class AgentTest {

    // Monday 28 Dec 2026, 10:00 IST.
    private static final Instant MONDAY = Instant.parse("2026-12-28T04:30:00Z");

    private MutableClock clock;
    private FakeTms fake;
    private String key;
    private ConversationStore store;
    private Agent agent;
    private Config config;
    private String lastLlmInput;

    @Before
    public void setUp() throws Exception {
        clock = new MutableClock(MONDAY, Agent.IST);
        fake = new FakeTms(clock, 1);
        String base = fake.start(0);
        key = fake.createTenant("test");
        config = new Config();
        store = new ConversationStore();
        TmsClient tms = new TmsClient(base, 8, 1, 0);
        agent = new Agent(tms, store, config, clock, null, BrandConfigs.load());
    }

    @After
    public void tearDown() {
        fake.stop();
    }

    private Conversation start(String reason) {
        String awb = Json.text(fake.createNdr(key, reason, null, "Kavya Sharma", "Mumbai", "Plum", 749), "awb");
        return agent.start(awb, key, "test");
    }

    private List<String> say(Conversation c, String text) {
        return agent.onCustomerMessage(c.id, text);
    }

    private JsonNode shipment(Conversation c) {
        return fake.shipment(key, c.awb);
    }

    @Test
    public void reattemptAskingForTheMissingSlot() {
        Conversation c = start("CUSTOMER_NOT_REACHABLE");
        assertEquals(1, agent.agentMessages(c).size());
        say(c, "tomorrow please");
        assertEquals("ASK_SLOT", c.lastReplyKind());
        say(c, "evening");
        assertEquals("CONFIRM_REATTEMPT", c.lastReplyKind());
        say(c, "ok");
        assertEquals(Conversation.Status.RESOLVED, c.status);
        assertEquals("2026-12-29", shipment(c).path("reattempts").get(0).path("date").asText());
        assertEquals("evening", shipment(c).path("reattempts").get(0).path("slot").asText());
    }

    @Test
    public void customerCorrectsTheSlotBeforeConfirming() {
        Conversation c = start("FUTURE_DELIVERY_REQUESTED");
        say(c, "deliver tomorrow morning");
        say(c, "no wait, make it evening");
        assertEquals("CONFIRM_REATTEMPT", c.lastReplyKind());
        say(c, "yes");
        assertEquals("evening", shipment(c).path("reattempts").get(0).path("slot").asText());
        assertEquals(1, fake.appliedCount(key, c.awb, "reattempt"));
    }

    @Test
    public void hinglishClockTime() {
        Conversation c = start("CUSTOMER_NOT_REACHABLE");
        say(c, "kal 6 baje aa jana");
        say(c, "haan");
        assertEquals("evening", shipment(c).path("reattempts").get(0).path("slot").asText());
    }

    @Test
    public void refusesSundayAndTooFar() {
        // Saturday 2 Jan 2027.
        clock.set(Instant.parse("2027-01-02T04:30:00Z"));
        Conversation c = start("CUSTOMER_NOT_REACHABLE");
        say(c, "tomorrow evening");
        assertEquals("SUNDAY", c.lastReplyKind());
        say(c, "next week");
        assertEquals("TOO_FAR", c.lastReplyKind());
        say(c, "Monday then");
        assertEquals("CONFIRM_REATTEMPT", c.lastReplyKind());
        say(c, "yes");
        assertEquals("2027-01-04", shipment(c).path("reattempts").get(0).path("date").asText());
    }

    @Test
    public void addressSentInPiecesAndBadPincodeNeverWritten() {
        Conversation c = start("ADDRESS_ISSUE");
        say(c, "My address is Flat 12, MG Road, pincode 56001");
        assertEquals("ASK_PINCODE_INVALID", c.lastReplyKind());
        say(c, "560001");
        assertEquals("ASK_ADDRESS_MISSING", c.lastReplyKind());
        say(c, "near City Mall");
        assertEquals("CONFIRM_ADDRESS", c.lastReplyKind());
        say(c, "yes correct");
        JsonNode address = shipment(c).path("address");
        assertEquals("Flat 12, MG Road", address.path("line1").asText());
        assertEquals("City Mall", address.path("landmark").asText());
        assertEquals("560001", address.path("pincode").asText());
        assertFalse(shipment(c).toString().contains("56001\\\""));
    }

    @Test
    public void unservedPincodeIsAskedAgain() {
        Conversation c = start("ADDRESS_ISSUE");
        say(c, "Flat 9, Lake View, near Big Bazaar, pincode 999999");
        assertEquals("PINCODE_NOT_SERVICEABLE", c.lastReplyKind());
        say(c, "sorry it is 400001");
        assertEquals("CONFIRM_ADDRESS", c.lastReplyKind());
    }

    @Test
    public void lostResponsesNeverCauseADoubleBooking() {
        // Every successful write "loses" its response, so the client retries each one.
        fake.setLoseRate(0.6);
        for (int i = 0; i < 15; i++) {
            Conversation c = start("CUSTOMER_NOT_REACHABLE");
            say(c, "day after tomorrow afternoon");
            say(c, "yes");
            say(c, "yes");
            assertEquals(1, fake.appliedCount(key, c.awb, "reattempt"));
            assertEquals(1, shipment(c).path("reattempts").size());
        }
    }

    @Test
    public void tmsDownHandsToTheDesk() {
        Conversation c = start("COD_NOT_READY");
        say(c, "can I pay online?");
        fake.setFailRate(1.0);
        say(c, "yes");
        assertEquals(Conversation.Status.HANDED_TO_OPS, c.status);
        assertEquals("WRITE_FAILED", c.lastReplyKind());
        fake.setFailRate(0);
        say(c, "hello?");
        assertEquals("WITH_DESK", c.lastReplyKind());
        assertEquals(0, fake.appliedCount(key, c.awb, "payment-mode"));
    }

    @Test
    public void notOrderedThenChangesMind() {
        Conversation c = start("CUSTOMER_REFUSED");
        say(c, "I never ordered this");
        assertEquals("CONFIRM_RTO_NOT_ORDERED", c.lastReplyKind());
        say(c, "no wait, my brother ordered it. send it tomorrow evening");
        assertEquals("CONFIRM_REATTEMPT", c.lastReplyKind());
        say(c, "yes");
        assertEquals(0, fake.appliedCount(key, c.awb, "rto"));
        assertEquals(1, fake.appliedCount(key, c.awb, "reattempt"));
    }

    @Test
    public void stopWorksEvenDuringHumanTakeoverAndBlocksFutureNdrs() {
        Conversation c = start("CUSTOMER_NOT_REACHABLE");
        agent.setTakeover(c.id, true);
        assertTrue(say(c, "kal shaam").isEmpty());
        say(c, "please stop messaging me");
        assertEquals(Conversation.Status.OPTED_OUT, c.status);
        assertEquals(1, fake.appliedCount(key, c.awb, "opt-out"));
        assertTrue(say(c, "hello").isEmpty());

        // A new NDR for the same phone number gets no message at all.
        com.fasterxml.jackson.databind.node.ObjectNode ndr =
                fake.createNdr(key, "CUSTOMER_NOT_REACHABLE", null, "Kavya Sharma", "Mumbai", "Plum", 300);
        ((com.fasterxml.jackson.databind.node.ObjectNode) ndr.get("customer")).put("phone", c.customerPhone);
        Conversation second = agent.startWithNdr(Json.text(ndr, "awb"), key, ndr, "test", null);
        assertEquals(Conversation.Status.OPTED_OUT, second.status);
        assertTrue(agent.agentMessages(second).isEmpty());
    }

    @Test
    public void neverPromisesADiscount() {
        Conversation c = start("COD_NOT_READY");
        List<String> replies = say(c, "give me 10% off and free delivery");
        assertEquals("NO_PROMISE", c.lastReplyKind());
        String reply = replies.get(0).toLowerCase();
        assertFalse(reply.contains("10%"));
        assertFalse(reply.contains("we will give"));
        assertEquals(0, fake.appliedCount(key, c.awb, "payment-mode"));
    }

    @Test
    public void oneReminderThenHandoff() {
        Conversation c = start("CUSTOMER_NOT_REACHABLE");
        clock.advance(Duration.ofMinutes(31));
        agent.tick();
        clock.advance(Duration.ofMinutes(5));
        agent.tick();
        assertEquals(2, agent.agentMessages(c).size());
        clock.advance(Duration.ofMinutes(61));
        agent.tick();
        assertEquals(Conversation.Status.HANDED_TO_OPS, c.status);
        assertEquals("no_reply", c.outcome);
        assertEquals(2, agent.agentMessages(c).size());
    }

    @Test
    public void tamilAndHindiRepliesUseTheirOwnScript() {
        Conversation c = start("CUSTOMER_NOT_REACHABLE");
        String tamil = say(c, "நாளை மாலை வாருங்கள்").get(0);
        assertTrue(tamil.matches("(?s).*[\\u0B80-\\u0BFF].*"));
        Conversation d = start("CUSTOMER_NOT_REACHABLE");
        String hindi = say(d, "कल सुबह आ जाइए").get(0);
        assertTrue(hindi.matches("(?s).*[\\u0900-\\u097F].*"));
    }

    @Test
    public void llmGetsOnlyMaskedTextAndOnlyForUnclearMessages() {
        LlmClassifier fakeLlm = new LlmClassifier() {
            @Override
            public Result classify(String maskedText, String reasonCode, String state) {
                lastLlmInput = maskedText;
                Result r = new Result();
                r.intent = "reattempt";
                r.dayOffset = 1;
                r.slot = "morning";
                r.tokens = 120;
                return r;
            }
        };
        Agent withLlm = new Agent(new TmsClient(fake.baseUrl(), 8, 1, 0), store, config, clock, fakeLlm,
                BrandConfigs.load());
        String awb = Json.text(fake.createNdr(key, "CUSTOMER_NOT_REACHABLE", null, "Kavya Sharma", "Pune", "Plum", 500), "awb");
        Conversation c = withLlm.start(awb, key, "test");
        withLlm.onCustomerMessage(c.id, "Kavya here, my number is 9876543210, bhai jab free ho tab bhejna");
        assertFalse(lastLlmInput.contains("9876543210"));
        assertFalse(lastLlmInput.contains("Kavya"));
        assertEquals("CONFIRM_REATTEMPT", c.lastReplyKind());
        assertEquals(1, c.llmCalls);

        lastLlmInput = null;
        withLlm.onCustomerMessage(c.id, "yes");
        assertEquals(null, lastLlmInput);
    }

    @Test
    public void brandWithoutPrepaidOffersAnotherSlot() {
        String awb = Json.text(fake.createNdr(key, "COD_NOT_READY", null, "Arjun K", "Delhi", "The Souled Store", 899), "awb");
        Conversation c = agent.start(awb, key, "test");
        say(c, "send me a UPI link");
        assertEquals("PREPAID_NOT_AVAILABLE", c.lastReplyKind());
        assertEquals(0, fake.appliedCount(key, c.awb, "payment-mode"));
    }
}
