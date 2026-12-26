package com.pranesh.ndrrescue.ops;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.pranesh.ndrrescue.Config;
import com.pranesh.ndrrescue.store.Conversation;
import com.pranesh.ndrrescue.store.Conversation.Status;
import com.pranesh.ndrrescue.store.ConversationStore;
import com.pranesh.ndrrescue.tms.TmsClient;
import com.pranesh.ndrrescue.util.Json;

/** The numbers Ritu asked for: contacted, resolved, rescued %, time to resolve, cost per rescue. */
public class Metrics {

    private final ConversationStore store;
    private final Config config;
    private final TmsClient tms;

    public Metrics(ConversationStore store, Config config, TmsClient tms) {
        this.store = store;
        this.config = config;
        this.tms = tms;
    }

    public ObjectNode compute() {
        int total = 0;
        int contacted = 0;
        int replied = 0;
        int resolved = 0;
        int rescued = 0;
        int rto = 0;
        int handedToOps = 0;
        int optedOut = 0;
        int closed = 0;
        int waiting = 0;
        int llmCalls = 0;
        long llmTokens = 0;
        List<Long> minutesToResolve = new ArrayList<Long>();
        for (Conversation c : store.all()) {
            total++;
            if (c.lastAgentAt > 0) {
                contacted++;
            }
            if (c.lastCustomerAt > 0) {
                replied++;
            }
            llmCalls += c.llmCalls;
            llmTokens += c.llmTokens;
            if (c.status == Status.RESOLVED) {
                resolved++;
                if ("rto".equals(c.outcome)) {
                    rto++;
                } else {
                    rescued++;
                }
                if (c.resolvedAt > 0) {
                    minutesToResolve.add((c.resolvedAt - c.createdAt) / 60000L);
                }
            } else if (c.status == Status.HANDED_TO_OPS) {
                handedToOps++;
            } else if (c.status == Status.OPTED_OUT) {
                optedOut++;
            } else if (c.status == Status.CLOSED) {
                closed++;
            } else {
                waiting++;
            }
        }
        double llmCost = llmTokens / 1000.0 * config.llmCostPer1kTokensInr;
        double channelCost = contacted * config.channelCostPerConversationInr;

        ObjectNode out = Json.object();
        out.put("total", total);
        out.put("contacted", contacted);
        out.put("replied", replied);
        out.put("resolved", resolved);
        out.put("rescued", rescued);
        out.put("rto_confirmed", rto);
        out.put("handed_to_ops", handedToOps);
        out.put("opted_out", optedOut);
        out.put("closed", closed);
        out.put("waiting", waiting);
        out.put("rescued_pct", contacted == 0 ? 0 : round1(100.0 * rescued / contacted));
        out.put("reply_rate_pct", contacted == 0 ? 0 : round1(100.0 * replied / contacted));
        if (minutesToResolve.isEmpty()) {
            out.putNull("median_minutes_to_resolve");
        } else {
            Collections.sort(minutesToResolve);
            out.put("median_minutes_to_resolve", minutesToResolve.get(minutesToResolve.size() / 2));
        }
        out.put("llm_calls", llmCalls);
        out.put("llm_cost_inr", round2(llmCost));
        out.put("cost_per_rescued_inr", rescued == 0 ? 0 : round2((llmCost + channelCost) / rescued));
        ObjectNode tmsStats = out.putObject("tms");
        tmsStats.put("requests", tms.requests.get());
        tmsStats.put("retries", tms.retries.get());
        tmsStats.put("rate_limited", tms.rateLimited.get());
        tmsStats.put("server_errors", tms.serverErrors.get());
        tmsStats.put("failed_after_retries", tms.failures.get());
        return out;
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }

    private static double round2(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
