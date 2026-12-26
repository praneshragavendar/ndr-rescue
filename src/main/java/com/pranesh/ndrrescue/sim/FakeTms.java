package com.pranesh.ndrrescue.sim;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.pranesh.ndrrescue.util.Json;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * A local copy of the Dellivery TMS sandbox for tests, the eval harness and offline demos.
 * Follows the documented API and can misbehave on purpose:
 *  - failRate: return 500 before doing anything,
 *  - loseRate: APPLY a write, then return 500 anyway (the "lost response" case).
 * It honours Idempotency-Key, so tests can prove a lost response never causes a double booking.
 */
public class FakeTms {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final String[] SLOTS = {"morning", "afternoon", "evening"};

    /** Everything one API key can see. */
    public static class Tenant {
        public final String key;
        final Map<String, ObjectNode> ndrs = new LinkedHashMap<String, ObjectNode>();
        final Map<String, ObjectNode> shipments = new HashMap<String, ObjectNode>();
        final Map<String, Object[]> idempotency = new HashMap<String, Object[]>();
        final Map<String, Integer> applied = new HashMap<String, Integer>();
        int counter = 1;

        Tenant(String key) {
            this.key = key;
        }
    }

    private final Map<String, Tenant> tenants = new ConcurrentHashMap<String, Tenant>();
    private final Clock clock;
    private final Random random;
    private final List<JsonNode> seed = new ArrayList<JsonNode>();
    private volatile double failRate;
    private volatile double loseRate;
    private HttpServer server;

    public FakeTms(Clock clock, long randomSeed) {
        this.clock = clock;
        this.random = new Random(randomSeed);
    }

    public void setFailRate(double rate) {
        this.failRate = rate;
    }

    public void setLoseRate(double rate) {
        this.loseRate = rate;
    }

    /** Seeds every new tenant with the NDRs from a pilot-pack jsonl file. */
    public void seedFromFile(String path) throws IOException {
        for (String line : Files.readAllLines(Paths.get(path), StandardCharsets.UTF_8)) {
            if (!line.trim().isEmpty()) {
                seed.add(Json.parse(line));
            }
        }
    }

    public String start(int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/", exchange -> {
            try {
                handle(exchange);
            } catch (Exception e) {
                send(exchange, 500, "{\"error\":\"fake tms crashed\"}");
            } finally {
                exchange.close();
            }
        });
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.start();
        return baseUrl();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    // ---------- helpers used by tests and the eval ----------

    public synchronized String createTenant(String name) {
        String key = "sk_fake_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        Tenant t = new Tenant(key);
        String prefix = "T" + (tenants.size() + 1);
        for (JsonNode s : seed) {
            ObjectNode ndr = s.deepCopy();
            ndr.put("awb", prefix + Json.text(s, "awb"));
            ndr.put("ndr_id", prefix + Json.text(s, "ndr_id"));
            addNdr(t, ndr);
        }
        tenants.put(key, t);
        return key;
    }

    public synchronized ObjectNode createNdr(String key, String reasonCode, String language, String customerName,
            String city, String brand, int codAmount) {
        Tenant t = tenants.get(key);
        ObjectNode ndr = Json.object();
        int n = t.counter++;
        ndr.put("ndr_id", "NDRFAKE" + n);
        ndr.put("awb", "FAKE" + (100000 + n));
        ndr.put("brand", brand == null ? "Mamaearth" : brand);
        ndr.put("reason_code", reasonCode);
        ndr.put("courier_remark", remarkFor(reasonCode));
        ndr.put("attempt_no", 1);
        ndr.put("attempted_at", clock.instant().toString());
        ndr.put("payment_mode", "COD");
        ndr.put("cod_amount", codAmount);
        ObjectNode customer = ndr.putObject("customer");
        customer.put("name", customerName == null ? "Test Customer" : customerName);
        customer.put("phone", "9" + (100000000 + random.nextInt(899999999)));
        if (language == null) {
            customer.putNull("preferred_language");
        } else {
            customer.put("preferred_language", language);
        }
        ObjectNode address = ndr.putObject("address");
        address.put("line1", "12, Old Street");
        address.put("city", city == null ? "Mumbai" : city);
        address.put("pincode", "400001");
        ndr.putArray("items").addObject().put("sku", "SKU1").put("name", "Item").put("qty", 1);
        addNdr(t, ndr);
        return ndr;
    }

    /** How many times an action really changed the shipment (2+ means a double booking). */
    public synchronized int appliedCount(String key, String awb, String action) {
        Integer n = tenants.get(key).applied.get(awb + "|" + action);
        return n == null ? 0 : n;
    }

    public synchronized ObjectNode shipment(String key, String awb) {
        return tenants.get(key).shipments.get(awb);
    }

    // ---------- the HTTP API ----------

    private void handle(HttpExchange ex) throws IOException {
        String method = ex.getRequestMethod();
        String path = ex.getRequestURI().getPath();
        Map<String, String> query = query(ex.getRequestURI().getRawQuery());
        String body = read(ex.getRequestBody());

        if ("POST".equals(method) && "/v1/sandbox/tenants".equals(path)) {
            String key = createTenant(Json.text(Json.parse(body), "name"));
            send(ex, 201, "{\"api_key\":\"" + key + "\"}");
            return;
        }
        String auth = ex.getRequestHeaders().getFirst("Authorization");
        Tenant tenant = auth == null ? null : tenants.get(auth.replace("Bearer ", "").trim());
        if (tenant == null) {
            send(ex, 401, "{\"error\":\"invalid api key\"}");
            return;
        }
        if (random.nextDouble() < failRate) {
            send(ex, 500, "{\"error\":\"internal error\"}");
            return;
        }

        synchronized (this) {
            if ("GET".equals(method) && "/v1/ndr".equals(path)) {
                listNdrs(ex, tenant, query);
                return;
            }
            if ("GET".equals(method) && path.startsWith("/v1/pincodes/")) {
                String pin = path.substring("/v1/pincodes/".length());
                if (servable(pin)) {
                    send(ex, 200, "{\"pincode\":\"" + pin + "\",\"serviceable\":true}");
                } else {
                    send(ex, 404, "{\"pincode\":\"" + pin + "\",\"serviceable\":false}");
                }
                return;
            }
            if ("POST".equals(method) && "/v1/sandbox/ndr".equals(path)) {
                JsonNode req = Json.parse(body);
                ObjectNode ndr = createNdr(tenant.key, Json.text(req, "reason_code"), Json.text(req, "language"),
                        Json.text(req, "customer_name"), null, null, 599);
                send(ex, 201, Json.write(ndr));
                return;
            }
            if (path.startsWith("/v1/shipments/")) {
                String[] parts = path.split("/");
                String awb = parts[3];
                ObjectNode shipment = tenant.shipments.get(awb);
                if (shipment == null) {
                    send(ex, 404, "{\"error\":\"unknown awb\"}");
                    return;
                }
                if ("GET".equals(method) && parts.length == 4) {
                    send(ex, 200, Json.write(shipment));
                    return;
                }
                if ("POST".equals(method) && parts.length == 5) {
                    write(ex, tenant, awb, shipment, parts[4], Json.parse(body),
                            ex.getRequestHeaders().getFirst("Idempotency-Key"));
                    return;
                }
            }
        }
        send(ex, 404, "{\"error\":\"not found\"}");
    }

    private void listNdrs(HttpExchange ex, Tenant tenant, Map<String, String> query) throws IOException {
        String awb = query.get("awb");
        String status = query.get("status");
        List<ObjectNode> matches = new ArrayList<ObjectNode>();
        for (ObjectNode ndr : tenant.ndrs.values()) {
            String a = Json.text(ndr, "awb");
            boolean open = "NDR".equals(Json.text(tenant.shipments.get(a), "status"));
            if (awb != null && !awb.equals(a)) {
                continue;
            }
            if (awb == null && "closed".equals(status) == open) {
                continue;
            }
            matches.add(ndr);
        }
        int perPage = Integer.parseInt(query.containsKey("per_page") ? query.get("per_page") : "50");
        int page = Integer.parseInt(query.containsKey("page") ? query.get("page") : "1");
        int from = (page - 1) * perPage;
        ObjectNode out = Json.object();
        ArrayNode data = out.putArray("data");
        for (int i = from; i < Math.min(matches.size(), from + perPage); i++) {
            data.add(matches.get(i));
        }
        out.put("page", page);
        if (from + perPage < matches.size()) {
            out.put("next_page", page + 1);
        } else {
            out.putNull("next_page");
        }
        send(ex, 200, Json.write(out));
    }

    private void write(HttpExchange ex, Tenant tenant, String awb, ObjectNode shipment, String action,
            JsonNode req, String idempotencyKey) throws IOException {
        if (idempotencyKey != null && tenant.idempotency.containsKey(idempotencyKey)) {
            Object[] saved = tenant.idempotency.get(idempotencyKey);
            send(ex, (Integer) saved[0], (String) saved[1]);
            return;
        }
        int status = 200;
        String response;
        String error = validate(action, req);
        if (error != null) {
            status = 422;
            response = "{\"error\":\"" + error + "\"}";
        } else {
            apply(tenant, awb, shipment, action, req);
            response = Json.write(shipment);
        }
        if (idempotencyKey != null) {
            tenant.idempotency.put(idempotencyKey, new Object[] {status, response});
        }
        if (status == 200 && random.nextDouble() < loseRate) {
            // The write happened, but the caller never hears about it.
            send(ex, 500, "{\"error\":\"upstream timeout\"}");
            return;
        }
        send(ex, status, response);
    }

    private String validate(String action, JsonNode req) {
        if ("reattempt".equals(action)) {
            LocalDate today = ZonedDateTime.ofInstant(clock.instant(), IST).toLocalDate();
            LocalDate date;
            try {
                date = LocalDate.parse(Json.text(req, "date"));
            } catch (Exception e) {
                return "invalid date";
            }
            if (date.isBefore(today) || date.isAfter(today.plusDays(3))) {
                return "date must be today to 3 days ahead";
            }
            if (date.getDayOfWeek() == DayOfWeek.SUNDAY) {
                return "no deliveries on Sunday";
            }
            String slot = Json.text(req, "slot");
            if (!"morning".equals(slot) && !"afternoon".equals(slot) && !"evening".equals(slot)) {
                return "invalid slot";
            }
        }
        if ("address".equals(action) && !servable(Json.text(req, "pincode"))) {
            return "pincode not serviceable";
        }
        if ("payment-mode".equals(action) && !"prepaid".equals(Json.text(req, "mode"))) {
            return "invalid mode";
        }
        if (!"reattempt".equals(action) && !"address".equals(action) && !"payment-mode".equals(action)
                && !"rto".equals(action) && !"opt-out".equals(action)) {
            return "unknown action";
        }
        return null;
    }

    private void apply(Tenant tenant, String awb, ObjectNode shipment, String action, JsonNode req) {
        String counterKey = awb + "|" + action;
        Integer n = tenant.applied.get(counterKey);
        tenant.applied.put(counterKey, n == null ? 1 : n + 1);
        if ("reattempt".equals(action)) {
            shipment.put("status", "REATTEMPT_SCHEDULED");
            ((ArrayNode) shipment.withArray("reattempts")).addObject()
                    .put("date", Json.text(req, "date")).put("slot", Json.text(req, "slot"));
        } else if ("address".equals(action)) {
            shipment.put("status", "ADDRESS_UPDATED");
            shipment.set("address", req.deepCopy());
        } else if ("payment-mode".equals(action)) {
            shipment.put("status", "PAYMENT_MODE_CHANGED");
            shipment.put("payment_mode", "PREPAID");
        } else if ("rto".equals(action)) {
            shipment.put("status", "RTO_CONFIRMED");
        } else if ("opt-out".equals(action)) {
            shipment.put("opted_out", true);
        }
        ((ArrayNode) shipment.withArray("timeline")).addObject()
                .put("at", clock.instant().toString()).put("event", action).put("detail", Json.write(req));
    }

    private void addNdr(Tenant t, ObjectNode ndr) {
        String awb = Json.text(ndr, "awb");
        t.ndrs.put(awb, ndr);
        ObjectNode shipment = Json.object();
        shipment.put("awb", awb);
        shipment.put("status", "NDR");
        shipment.put("payment_mode", "COD");
        shipment.putArray("timeline").addObject().put("at", clock.instant().toString()).put("event", "ndr")
                .put("detail", Json.text(ndr, "reason_code"));
        t.shipments.put(awb, shipment);
    }

    private static boolean servable(String pin) {
        return pin != null && pin.matches("[1-9]\\d{5}") && !pin.equals("999999");
    }

    private static String remarkFor(String reason) {
        if ("ADDRESS_ISSUE".equals(reason)) {
            return "Address incomplete, house number missing";
        }
        if ("COD_NOT_READY".equals(reason)) {
            return "Customer did not have cash";
        }
        if ("CUSTOMER_REFUSED".equals(reason)) {
            return "Refused at door";
        }
        if ("FUTURE_DELIVERY_REQUESTED".equals(reason)) {
            return "Customer asked to come later";
        }
        return "Phone switched off, no answer at door";
    }

    private static Map<String, String> query(String raw) {
        Map<String, String> map = new HashMap<String, String>();
        if (raw == null) {
            return map;
        }
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                try {
                    map.put(pair.substring(0, eq), URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
                } catch (Exception ignored) {
                    // skip bad pairs
                }
            }
        }
        return map;
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        while ((n = in.read(chunk)) != -1) {
            buffer.write(chunk, 0, n);
        }
        return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
    }

    private static void send(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json");
        ex.sendResponseHeaders(status, bytes.length);
        OutputStream out = ex.getResponseBody();
        out.write(bytes);
        out.close();
    }

    /** Silences the unused-constant warning for slot names, which tests may use. */
    public static String[] slots() {
        return SLOTS.clone();
    }
}
