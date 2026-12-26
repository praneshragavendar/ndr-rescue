package com.pranesh.ndrrescue.ops;

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

import com.fasterxml.jackson.databind.JsonNode;
import com.pranesh.ndrrescue.Config;
import com.pranesh.ndrrescue.agent.Agent;
import com.pranesh.ndrrescue.store.Conversation;
import com.pranesh.ndrrescue.store.ConversationStore;
import com.pranesh.ndrrescue.tms.TmsClient;
import com.pranesh.ndrrescue.tms.TmsException;
import com.pranesh.ndrrescue.util.Json;

/**
 * Brings new NDRs in. Karan said the webhook drops events, so we poll the paginated feed too,
 * and both paths share one "seen" set so an NDR never starts two conversations.
 */
public class NdrIntake {

    private static final Logger LOG = Logger.getLogger(NdrIntake.class.getName());

    private final Agent agent;
    private final TmsClient tms;
    private final ConversationStore store;
    private final Config config;
    private final Set<String> seen = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());

    public NdrIntake(Agent agent, TmsClient tms, ConversationStore store, Config config) {
        this.agent = agent;
        this.tms = tms;
        this.store = store;
        this.config = config;
    }

    /** One polling run: read open NDRs page by page, stop once pollMaxNew new chats are started. */
    public int pollOnce() {
        if (config.tmsApiKey == null) {
            return 0;
        }
        int started = 0;
        int page = 1;
        try {
            for (int fetched = 0; fetched < 40 && started < config.pollMaxNew; fetched++) {
                JsonNode body = tms.get(config.tmsApiKey, "/v1/ndr?status=open&page=" + page + "&per_page=50");
                for (JsonNode ndr : TmsClient.items(body)) {
                    if (started >= config.pollMaxNew) {
                        break;
                    }
                    if (startIfNew(ndr, "poller") != null) {
                        started++;
                    }
                }
                JsonNode next = body.get("next_page");
                if (next == null || next.isNull() || next.asInt(0) <= page) {
                    break;
                }
                page = next.asInt();
            }
        } catch (TmsException e) {
            LOG.warning("Polling failed: " + e.getMessage());
        }
        return started;
    }

    /** Webhook body: {"event":"ndr.created","data":{...}} or the NDR itself. */
    public Conversation fromWebhook(JsonNode body) {
        JsonNode ndr = body.has("data") ? body.get("data") : (body.has("ndr") ? body.get("ndr") : body);
        if (config.tmsApiKey == null || Json.text(ndr, "awb") == null) {
            return null;
        }
        return startIfNew(ndr, "webhook");
    }

    /** Asks the sandbox for a fresh test NDR and starts a conversation for it (console demo button). */
    public Conversation demo(String reasonCode, String language, String customerName) throws TmsException {
        if (config.tmsApiKey == null) {
            throw new IllegalStateException("Set TMS_API_KEY to create demo NDRs.");
        }
        com.fasterxml.jackson.databind.node.ObjectNode req = Json.object();
        req.put("reason_code", reasonCode);
        req.put("language", language);
        req.put("customer_name", customerName == null ? "Demo Customer" : customerName);
        com.pranesh.ndrrescue.tms.TmsResponse r = tms.write(config.tmsApiKey, "/v1/sandbox/ndr", req, null);
        JsonNode created = r.body;
        JsonNode awbNode = created.findValue("awb");
        if (awbNode == null) {
            throw new TmsException(r.status, "Sandbox did not return an AWB");
        }
        String awb = awbNode.asText();
        seen.add(awb);
        return agent.start(awb, config.tmsApiKey, "demo");
    }

    private Conversation startIfNew(JsonNode ndr, String source) {
        String awb = Json.text(ndr, "awb");
        if (awb == null || !seen.add(awb) || store.hasActiveFor(awb)) {
            return null;
        }
        return agent.startWithNdr(awb, config.tmsApiKey, ndr, source, null);
    }
}
