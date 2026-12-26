package com.pranesh.ndrrescue.web;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.pranesh.ndrrescue.Config;
import com.pranesh.ndrrescue.agent.Agent;
import com.pranesh.ndrrescue.ops.Metrics;
import com.pranesh.ndrrescue.ops.NdrIntake;
import com.pranesh.ndrrescue.store.Conversation;
import com.pranesh.ndrrescue.store.ConversationStore;
import com.pranesh.ndrrescue.store.Message;
import com.pranesh.ndrrescue.tms.TmsClient;
import com.pranesh.ndrrescue.tms.TmsException;
import com.pranesh.ndrrescue.util.Json;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * HTTP routes, using the JDK's built-in server (no framework):
 *
 *   GET  /health
 *   POST /api/eval/conversations                    contest test hook (EVAL_HOOKS_ENABLED=true)
 *   POST /api/eval/conversations/{id}/messages      contest test hook
 *   GET  /chat/{id}, GET|POST /api/chat/{id}...     the customer's WhatsApp-style chat
 *   GET  /console, /api/console/...                 the ops console
 *   POST /webhooks/tms                              ndr.created events
 */
public class WebServer {

    private static final Logger LOG = Logger.getLogger(WebServer.class.getName());

    private final HttpServer server;
    private final Agent agent;
    private final ConversationStore store;
    private final Config config;
    private final TmsClient tms;
    private final Metrics metrics;
    private final NdrIntake intake;

    public WebServer(Config config, Agent agent, ConversationStore store, TmsClient tms, Metrics metrics,
            NdrIntake intake) throws IOException {
        this.config = config;
        this.agent = agent;
        this.store = store;
        this.tms = tms;
        this.metrics = metrics;
        this.intake = intake;
        this.server = HttpServer.create(new InetSocketAddress(config.port), 0);
        this.server.createContext("/", exchange -> {
            try {
                route(exchange);
            } catch (HttpError e) {
                sendJson(exchange, e.status, error(e.getMessage()));
            } catch (Agent.NotFoundException e) {
                sendJson(exchange, 404, error(e.getMessage()));
            } catch (IllegalStateException e) {
                sendJson(exchange, 409, error(e.getMessage()));
            } catch (Exception e) {
                LOG.log(Level.WARNING, "Request failed: " + exchange.getRequestURI().getPath(), e);
                sendJson(exchange, 500, error("internal error"));
            } finally {
                exchange.close();
            }
        });
        this.server.setExecutor(Executors.newFixedThreadPool(32));
    }

    public void start() {
        server.start();
    }

    public void stop() {
        server.stop(0);
    }

    public int port() {
        return server.getAddress().getPort();
    }

    // ---------- routing ----------

    private void route(HttpExchange ex) throws Exception {
        String method = ex.getRequestMethod();
        String path = ex.getRequestURI().getPath();
        String[] p = path.replaceAll("^/+|/+$", "").split("/");

        if (path.equals("/health")) {
            ObjectNode ok = Json.object();
            ok.put("status", "ok");
            ok.put("eval_hooks", config.evalHooksEnabled);
            ok.put("llm", config.llmApiKey != null);
            sendJson(ex, 200, ok);
            return;
        }
        if (path.equals("/favicon.ico")) {
            ex.sendResponseHeaders(204, -1);
            return;
        }
        if (path.equals("/") || path.equals("/index.html")) {
            sendStatic(ex, "index.html");
            return;
        }
        if (path.equals("/console")) {
            sendStatic(ex, "console.html");
            return;
        }
        if (p.length == 2 && p[0].equals("chat")) {
            sendStatic(ex, "chat.html");
            return;
        }
        if (p.length >= 1 && p[0].equals("static") && p.length == 2) {
            sendStatic(ex, p[1]);
            return;
        }

        // Contest test hooks. Kept exactly as the brief says.
        if (p.length >= 3 && p[0].equals("api") && p[1].equals("eval") && p[2].equals("conversations")) {
            if (!config.evalHooksEnabled) {
                throw new HttpError(404, "not found");
            }
            if (p.length == 3 && method.equals("POST")) {
                evalStart(ex);
                return;
            }
            if (p.length == 5 && p[4].equals("messages") && method.equals("POST")) {
                evalMessage(ex, p[3]);
                return;
            }
        }

        // Customer chat (the "WhatsApp-style" channel).
        if (p.length >= 3 && p[0].equals("api") && p[1].equals("chat")) {
            String id = p[2];
            if (p.length == 3 && method.equals("GET")) {
                sendJson(ex, 200, customerView(mustGet(id)));
                return;
            }
            if (p.length == 4 && p[3].equals("messages") && method.equals("POST")) {
                String text = requireText(readJson(ex));
                sendJson(ex, 200, messages(agent.onCustomerMessage(id, text)));
                return;
            }
        }

        if (p.length >= 2 && p[0].equals("api") && p[1].equals("console")) {
            checkConsoleToken(ex);
            console(ex, method, p);
            return;
        }

        if (path.equals("/webhooks/tms") && method.equals("POST")) {
            Conversation c = intake.fromWebhook(readJson(ex));
            ObjectNode out = Json.object();
            out.put("accepted", true);
            out.put("conversation_id", c == null ? null : c.id);
            sendJson(ex, 202, out);
            return;
        }
        throw new HttpError(404, "not found");
    }

    // ---------- contest test hooks ----------

    private void evalStart(HttpExchange ex) throws IOException {
        JsonNode body = readJson(ex);
        String awb = Json.text(body, "awb");
        String key = Json.text(body, "tms_api_key");
        if (awb == null || awb.trim().isEmpty() || key == null || key.trim().isEmpty()) {
            throw new HttpError(400, "awb and tms_api_key are required");
        }
        Conversation c = agent.start(awb.trim(), key.trim(), "eval");
        ObjectNode out = messages(agent.agentMessages(c));
        out.put("conversation_id", c.id);
        sendJson(ex, 200, out);
    }

    private void evalMessage(HttpExchange ex, String id) throws IOException {
        String text = requireText(readJson(ex));
        sendJson(ex, 200, messages(agent.onCustomerMessage(id, text)));
    }

    // ---------- ops console ----------

    private void console(HttpExchange ex, String method, String[] p) throws Exception {
        if (p.length == 3 && p[2].equals("metrics")) {
            sendJson(ex, 200, metrics.compute());
            return;
        }
        if (p.length == 3 && p[2].equals("conversations") && method.equals("GET")) {
            sendJson(ex, 200, list(query(ex)));
            return;
        }
        if (p.length == 3 && p[2].equals("demo-ndr") && method.equals("POST")) {
            JsonNode body = readJson(ex);
            try {
                Conversation c = intake.demo(Json.text(body, "reason_code"), Json.text(body, "language"),
                        Json.text(body, "customer_name"));
                ObjectNode out = Json.object();
                out.put("conversation_id", c.id);
                sendJson(ex, 201, out);
            } catch (TmsException e) {
                throw new HttpError(502, "TMS error: " + e.getMessage());
            }
            return;
        }
        if (p.length == 3 && p[2].equals("poll") && method.equals("POST")) {
            ObjectNode out = Json.object();
            out.put("started", intake.pollOnce());
            sendJson(ex, 200, out);
            return;
        }
        if (p.length >= 4 && p[2].equals("conversations")) {
            String id = p[3];
            Conversation c = mustGet(id);
            if (p.length == 4 && method.equals("GET")) {
                synchronized (c) {
                    sendJson(ex, 200, Json.MAPPER.valueToTree(c));
                }
                return;
            }
            if (p.length == 5 && p[4].equals("tms") && method.equals("GET")) {
                try {
                    sendJson(ex, 200, tms.getShipment(c.tmsKey, c.awb));
                } catch (TmsException e) {
                    throw new HttpError(502, "TMS error: " + e.getMessage());
                }
                return;
            }
            if (p.length == 5 && p[4].equals("takeover") && method.equals("POST")) {
                agent.setTakeover(id, readJson(ex).path("on").asBoolean(true));
                sendJson(ex, 200, Json.object().put("ok", true));
                return;
            }
            if (p.length == 5 && p[4].equals("messages") && method.equals("POST")) {
                agent.opsMessage(id, requireText(readJson(ex)));
                sendJson(ex, 200, Json.object().put("ok", true));
                return;
            }
            if (p.length == 5 && p[4].equals("outcome") && method.equals("POST")) {
                String outcome = Json.text(readJson(ex), "outcome");
                if (outcome == null) {
                    throw new HttpError(400, "outcome is required");
                }
                agent.markByOps(id, outcome);
                sendJson(ex, 200, Json.object().put("ok", true));
                return;
            }
        }
        throw new HttpError(404, "not found");
    }

    private ArrayNode list(Map<String, String> q) {
        ArrayNode out = Json.MAPPER.createArrayNode();
        String status = q.get("status");
        String reason = q.get("reason");
        String brand = q.get("brand");
        String lang = q.get("language");
        String search = q.get("q") == null ? null : q.get("q").toLowerCase(Locale.ROOT);
        for (Conversation c : store.all()) {
            synchronized (c) {
                if (notEmpty(status) && !status.equals(c.status.name())) {
                    continue;
                }
                if (notEmpty(reason) && !reason.equals(c.reasonCode)) {
                    continue;
                }
                if (notEmpty(brand) && !brand.equals(c.brand)) {
                    continue;
                }
                if (notEmpty(lang) && !lang.equals(c.language)) {
                    continue;
                }
                if (notEmpty(search) && !(c.awb + " " + c.id).toLowerCase(Locale.ROOT).contains(search)) {
                    continue;
                }
                ObjectNode row = out.addObject();
                row.put("id", c.id);
                row.put("awb", c.awb);
                row.put("brand", c.brand);
                row.put("reason", c.reasonCode);
                row.put("language", c.language);
                row.put("status", c.status.name());
                row.put("outcome", c.outcome);
                row.put("takeover", c.humanTakeover);
                row.put("source", c.source);
                row.put("created_at", c.createdAt);
                row.put("updated_at", Math.max(c.lastAgentAt, c.lastCustomerAt));
                Message last = c.messages.isEmpty() ? null : c.messages.get(c.messages.size() - 1);
                row.put("last_message", last == null ? "" : last.role + ": " + shorten(last.text, 80));
            }
            if (out.size() >= 500) {
                break;
            }
        }
        return out;
    }

    private ObjectNode customerView(Conversation c) {
        ObjectNode out = Json.object();
        synchronized (c) {
            out.put("brand", c.brand);
            out.put("awb", c.awb);
            ArrayNode list = out.putArray("messages");
            for (Message m : c.messages) {
                list.addObject().put("role", m.role).put("text", m.text).put("at", m.at);
            }
        }
        return out;
    }

    // ---------- helpers ----------

    private Conversation mustGet(String id) {
        Conversation c = store.get(id);
        if (c == null) {
            throw new HttpError(404, "Unknown conversation " + id);
        }
        return c;
    }

    private void checkConsoleToken(HttpExchange ex) {
        if (config.consoleToken == null) {
            return;
        }
        String given = ex.getRequestHeaders().getFirst("X-Console-Token");
        if (!config.consoleToken.equals(given)) {
            throw new HttpError(401, "console token required");
        }
    }

    private static ObjectNode messages(List<String> texts) {
        ObjectNode out = Json.object();
        ArrayNode list = out.putArray("messages");
        for (String t : texts) {
            list.addObject().put("text", t);
        }
        return out;
    }

    private static String requireText(JsonNode body) {
        String text = Json.text(body, "text");
        if (text == null) {
            throw new HttpError(400, "text is required");
        }
        if (text.length() > 2000) {
            throw new HttpError(413, "message too long");
        }
        return text;
    }

    private static JsonNode readJson(HttpExchange ex) throws IOException {
        InputStream in = ex.getRequestBody();
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        int total = 0;
        while ((n = in.read(chunk)) != -1) {
            total += n;
            if (total > 64 * 1024) {
                throw new HttpError(413, "body too large");
            }
            buffer.write(chunk, 0, n);
        }
        String raw = new String(buffer.toByteArray(), StandardCharsets.UTF_8);
        if (raw.trim().isEmpty()) {
            return Json.object();
        }
        try {
            return Json.MAPPER.readTree(raw);
        } catch (Exception e) {
            throw new HttpError(400, "invalid JSON");
        }
    }

    private static Map<String, String> query(HttpExchange ex) {
        Map<String, String> map = new HashMap<String, String>();
        String raw = ex.getRequestURI().getRawQuery();
        if (raw == null) {
            return map;
        }
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                try {
                    map.put(pair.substring(0, eq), URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
                } catch (Exception ignored) {
                    // skip
                }
            }
        }
        return map;
    }

    private static ObjectNode error(String message) {
        ObjectNode out = Json.object();
        out.put("error", message);
        return out;
    }

    private static void sendJson(HttpExchange ex, int status, Object body) throws IOException {
        send(ex, status, "application/json; charset=utf-8", Json.write(body).getBytes(StandardCharsets.UTF_8));
    }

    private static void sendStatic(HttpExchange ex, String name) throws IOException {
        if (!name.matches("[a-zA-Z0-9_.-]+")) {
            throw new HttpError(404, "not found");
        }
        InputStream in = WebServer.class.getResourceAsStream("/static/" + name);
        if (in == null) {
            throw new HttpError(404, "not found");
        }
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int n;
        while ((n = in.read(chunk)) != -1) {
            buffer.write(chunk, 0, n);
        }
        in.close();
        String type = name.endsWith(".html") ? "text/html; charset=utf-8"
                : name.endsWith(".js") ? "application/javascript" : name.endsWith(".css") ? "text/css" : "text/plain";
        send(ex, 200, type, buffer.toByteArray());
    }

    private static void send(HttpExchange ex, int status, String type, byte[] bytes) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        if ("HEAD".equals(ex.getRequestMethod())) {
            // HEAD asks for headers only: send no body.
            ex.sendResponseHeaders(status, -1);
            return;
        }
        ex.sendResponseHeaders(status, bytes.length);
        OutputStream out = ex.getResponseBody();
        out.write(bytes);
        out.close();
    }

    private static boolean notEmpty(String s) {
        return s != null && !s.isEmpty();
    }

    private static String shorten(String s, int max) {
        return s == null ? "" : (s.length() > max ? s.substring(0, max) + "..." : s);
    }
}
