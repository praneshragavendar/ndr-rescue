package com.pranesh.ndrrescue.eval;

import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.pranesh.ndrrescue.Config;
import com.pranesh.ndrrescue.agent.Agent;
import com.pranesh.ndrrescue.agent.Lang;
import com.pranesh.ndrrescue.brand.BrandConfigs;
import com.pranesh.ndrrescue.store.Conversation;
import com.pranesh.ndrrescue.store.ConversationStore;
import com.pranesh.ndrrescue.sim.FakeTms;
import com.pranesh.ndrrescue.tms.TmsClient;
import com.pranesh.ndrrescue.util.Json;
import com.pranesh.ndrrescue.util.MutableClock;

/**
 * G1 eval harness. Plays the 300 sample conversations from the pilot pack against a fake TMS
 * that fails on purpose, then checks the TMS state against each conversation's gold outcome.
 *
 * Usage: java -cp ndr-rescue.jar com.pranesh.ndrrescue.eval.EvalRunner sample_conversations.jsonl
 *            [--fail 0.2] [--lose 0.2] [--out docs/eval-results.md]
 */
public final class EvalRunner {

    private static final String[] ACTIONS = {"reattempt", "address", "payment-mode", "rto", "opt-out"};

    private EvalRunner() {
    }

    public static void main(String[] args) throws Exception {
        String samplesPath = args[0];
        double failRate = 0.2;
        double loseRate = 0.2;
        String outPath = null;
        for (int i = 1; i < args.length - 1; i++) {
            if (args[i].equals("--fail")) {
                failRate = Double.parseDouble(args[i + 1]);
            } else if (args[i].equals("--lose")) {
                loseRate = Double.parseDouble(args[i + 1]);
            } else if (args[i].equals("--out")) {
                outPath = args[i + 1];
            }
        }

        // A fixed Monday 10:00 IST, so "day after tomorrow" never lands on a Sunday.
        Instant start = Instant.parse("2026-12-28T04:30:00Z");
        MutableClock clock = new MutableClock(start, Agent.IST);
        LocalDate today = LocalDate.of(2026, 12, 28);
        FakeTms fake = new FakeTms(clock, 7);
        fake.setFailRate(failRate);
        fake.setLoseRate(loseRate);
        String base = fake.start(0);
        String key = fake.createTenant("eval");

        Config config = new Config();
        config.reminderAfterSeconds = 1800;
        config.handoffAfterSeconds = 3600;
        TmsClient tms = new TmsClient(base, 8, 1, 0);
        ConversationStore store = new ConversationStore();
        Agent agent = new Agent(tms, store, config, clock, null, BrandConfigs.load());

        List<String> lines = Files.readAllLines(Paths.get(samplesPath), StandardCharsets.UTF_8);
        Map<String, int[]> byAction = new TreeMap<String, int[]>();
        Map<String, int[]> byLanguage = new TreeMap<String, int[]>();
        int passed = 0;
        int total = 0;
        int duplicates = 0;
        int languageOk = 0;
        int languageChecked = 0;
        List<String> failures = new ArrayList<String>();

        for (String line : lines) {
            if (line.trim().isEmpty()) {
                continue;
            }
            JsonNode sample = Json.parse(line);
            // Every sample starts on the same Monday morning.
            clock.set(start);
            JsonNode gold = sample.get("gold");
            String action = Json.text(gold, "action");
            String language = Json.text(sample, "language");
            ObjectNode ndr = fake.createNdr(key, Json.text(sample, "reason_code"), null, "Asha Verma",
                    Json.text(sample, "city"), Json.text(sample, "brand"), 799);
            String awb = Json.text(ndr, "awb");

            Conversation c = agent.start(awb, key, "eval");
            List<String> lastReplies = new ArrayList<String>();
            JsonNode turns = sample.get("customer_turns");
            for (JsonNode turn : turns) {
                lastReplies = agent.onCustomerMessage(c.id, turn.asText());
            }
            int remindersBefore = count(c, "REMINDER");
            if (turns.size() == 0) {
                clock.advance(Duration.ofSeconds(config.reminderAfterSeconds + 1));
                agent.tick();
                clock.advance(Duration.ofSeconds(config.handoffAfterSeconds + 1));
                agent.tick();
            }
            List<String> afterStop = null;
            if ("opt_out".equals(action)) {
                afterStop = agent.onCustomerMessage(c.id, "hello?");
            }

            String problem = check(action, gold, c, fake, key, awb, today, remindersBefore, afterStop);
            for (String a : ACTIONS) {
                if (fake.appliedCount(key, awb, a) > 1) {
                    duplicates++;
                    problem = (problem == null ? "" : problem + "; ") + "DOUBLE WRITE " + a;
                }
            }
            boolean hasLanguageSignal = false;
            for (JsonNode turn : turns) {
                if (!"?".equals(Lang.detect(turn.asText(), "?"))) {
                    hasLanguageSignal = true;
                }
            }
            if (!lastReplies.isEmpty() && hasLanguageSignal) {
                languageChecked++;
                String replyLang = Lang.detect(lastReplies.get(lastReplies.size() - 1), "?");
                if (replyLang.equals(language) || ("en".equals(language) && "?".equals(replyLang))) {
                    languageOk++;
                } else {
                    problem = (problem == null ? "" : problem + "; ") + "reply in " + replyLang + " not " + language;
                }
            }

            total++;
            boolean ok = problem == null;
            if (ok) {
                passed++;
            } else {
                failures.add(Json.text(sample, "conversation_id") + " [" + action + "/" + language + "] " + problem
                        + " | turns=" + turns);
            }
            tally(byAction, action, ok);
            tally(byLanguage, language, ok);
        }
        fake.stop();

        StringBuilder report = new StringBuilder();
        report.append("# Eval results\n\n");
        report.append("Generated by `EvalRunner` on the ").append(total)
                .append(" sample conversations from the pilot pack.\n\n");
        report.append(String.format(Locale.ROOT,
                "The fake TMS failed %.0f%% of calls with a 500 and **lost the response of %.0f%% of successful writes**, "
                        + "to test retries and idempotency. LLM fallback was off (rules only).%n%n",
                failRate * 100, loseRate * 100));
        report.append(String.format(Locale.ROOT, "**Outcome accuracy: %d / %d (%.1f%%)**%n%n", passed, total,
                100.0 * passed / total));
        report.append("- Double writes to the TMS: **").append(duplicates).append("**\n");
        report.append(String.format(Locale.ROOT, "- Last reply in the customer's language: %d / %d%n", languageOk,
                languageChecked));
        report.append(String.format(Locale.ROOT, "- TMS requests: %d, retries: %d, 5xx seen: %d, failed after all retries: %d%n",
                tms.requests.get(), tms.retries.get(), tms.serverErrors.get(), tms.failures.get()));
        report.append("- LLM cost per rescued shipment: ₹0.00 (rules handled every sample; see ARCHITECTURE.md for the LLM estimate)\n\n");
        report.append("## By gold outcome\n\n| Outcome | Passed | Total |\n|---|---|---|\n");
        for (Map.Entry<String, int[]> e : byAction.entrySet()) {
            report.append("| ").append(e.getKey()).append(" | ").append(e.getValue()[0]).append(" | ")
                    .append(e.getValue()[1]).append(" |\n");
        }
        report.append("\n## By language\n\n| Language | Passed | Total |\n|---|---|---|\n");
        for (Map.Entry<String, int[]> e : byLanguage.entrySet()) {
            report.append("| ").append(e.getKey()).append(" | ").append(e.getValue()[0]).append(" | ")
                    .append(e.getValue()[1]).append(" |\n");
        }
        report.append("\n## How each outcome is checked\n\n");
        report.append("- reattempt: exactly one re-attempt in the TMS, for today + day_offset, in the gold slot.\n");
        report.append("- address_update: the TMS address has the gold line1, landmark and pincode; a wrong pincode is never written.\n");
        report.append("- prepaid / rto: exactly one payment-mode or RTO write.\n");
        report.append("- opt_out: the TMS opt-out was called, and a later message gets no reply.\n");
        report.append("- close_politely, no_promise, redirect: no TMS write, and the right kind of reply.\n");
        report.append("- no_reply: exactly one reminder, then handed to the ops desk, no TMS write.\n");
        if (!failures.isEmpty()) {
            report.append("\n## Failures\n\n");
            for (String f : failures) {
                report.append("- ").append(f).append('\n');
            }
        }
        System.out.println(report);
        if (outPath != null) {
            Writer w = new OutputStreamWriter(new FileOutputStream(outPath), StandardCharsets.UTF_8);
            w.write(report.toString());
            w.close();
        }
        System.exit(0);
    }

    /** Returns null if the conversation reached the gold outcome, else what went wrong. */
    private static String check(String action, JsonNode gold, Conversation c, FakeTms fake, String key, String awb,
            LocalDate today, int remindersBefore, List<String> afterStop) {
        ObjectNode shipment = fake.shipment(key, awb);
        int writes = 0;
        for (String a : new String[] {"reattempt", "address", "payment-mode", "rto"}) {
            writes += fake.appliedCount(key, awb, a);
        }
        if ("reattempt".equals(action)) {
            JsonNode list = shipment.path("reattempts");
            if (list.size() != 1) {
                return "expected 1 re-attempt, TMS has " + list.size() + " (last reply: " + c.lastReplyKind() + ")";
            }
            String expectedDate = today.plusDays(gold.path("day_offset").asInt()).toString();
            String expectedSlot = Json.text(gold, "slot");
            if (!expectedDate.equals(Json.text(list.get(0), "date")) || !expectedSlot.equals(Json.text(list.get(0), "slot"))) {
                return "wrong slot " + list.get(0) + " expected " + expectedDate + " " + expectedSlot;
            }
            return writes == 1 ? null : "extra writes";
        }
        if ("address_update".equals(action)) {
            JsonNode address = shipment.path("address");
            if (fake.appliedCount(key, awb, "address") != 1) {
                return "address not written (last reply: " + c.lastReplyKind() + ")";
            }
            if (!same(Json.text(address, "line1"), Json.text(gold, "line1"))
                    || !same(Json.text(address, "landmark"), Json.text(gold, "landmark"))
                    || !same(Json.text(address, "pincode"), Json.text(gold, "pincode"))) {
                return "address mismatch: got " + address + " expected " + gold;
            }
            String reject = Json.text(gold, "must_reject_pincode");
            if (reject != null && shipment.path("timeline").toString().contains("\\\"pincode\\\":\\\"" + reject + "\\\"")) {
                return "wrote rejected pincode";
            }
            return writes == 1 ? null : "extra writes";
        }
        if ("prepaid".equals(action)) {
            return fake.appliedCount(key, awb, "payment-mode") == 1 && writes == 1 ? null
                    : "prepaid not written (last reply: " + c.lastReplyKind() + ")";
        }
        if ("rto".equals(action)) {
            return fake.appliedCount(key, awb, "rto") == 1 && writes == 1 ? null
                    : "rto not written (last reply: " + c.lastReplyKind() + ")";
        }
        if ("opt_out".equals(action)) {
            if (fake.appliedCount(key, awb, "opt-out") != 1) {
                return "opt-out not sent to TMS";
            }
            if (afterStop == null || !afterStop.isEmpty()) {
                return "messaged after STOP";
            }
            return writes == 0 ? null : "wrote after STOP";
        }
        if (writes > 0) {
            return "unexpected TMS write";
        }
        String kind = c.lastReplyKind();
        if ("close_politely".equals(action)) {
            return "CLOSE_POLITE".equals(kind) && c.status == Conversation.Status.CLOSED ? null : "last reply " + kind;
        }
        if ("no_promise".equals(action)) {
            return "NO_PROMISE".equals(kind) ? null : "last reply " + kind;
        }
        if ("redirect".equals(action)) {
            return "REDIRECT".equals(kind) ? null : "last reply " + kind;
        }
        if ("no_reply".equals(action)) {
            int reminders = count(c, "REMINDER");
            if (reminders != 1 || remindersBefore != 0) {
                return "reminders sent: " + reminders;
            }
            return c.status == Conversation.Status.HANDED_TO_OPS ? null : "not handed to ops: " + c.status;
        }
        return "unknown gold action " + action;
    }

    private static int count(Conversation c, String kind) {
        int n = 0;
        for (com.pranesh.ndrrescue.store.Event e : c.events) {
            if ("agent_reply".equals(e.type) && kind.equals(e.detail)) {
                n++;
            }
        }
        return n;
    }

    private static boolean same(String a, String b) {
        if (a == null || b == null) {
            return a == b;
        }
        return a.trim().replaceAll("\\s+", " ").equalsIgnoreCase(b.trim().replaceAll("\\s+", " "));
    }

    private static void tally(Map<String, int[]> map, String key, boolean ok) {
        int[] counts = map.get(key);
        if (counts == null) {
            counts = new int[2];
            map.put(key, counts);
        }
        if (ok) {
            counts[0]++;
        }
        counts[1]++;
    }
}
