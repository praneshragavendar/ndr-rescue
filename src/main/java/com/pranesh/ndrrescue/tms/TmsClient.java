package com.pranesh.ndrrescue.tms;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.pranesh.ndrrescue.util.Hash;
import com.pranesh.ndrrescue.util.Json;

/**
 * Talks to the Dellivery TMS.
 *
 * The TMS is slow, rate limited (30/min per key) and returns random 500s, so every call:
 *  1. waits for a free slot in our own per-key rate limiter,
 *  2. retries 5xx and network errors with exponential backoff and jitter,
 *  3. honours 429 Retry-After,
 *  4. sends an Idempotency-Key on writes, so a retried write is applied only once
 *     even when the TMS applied it but the response was lost.
 */
public class TmsClient {

    /** Lets tests replace Thread.sleep. */
    public interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private static final String[] LIST_FIELDS = {"data", "items", "results", "ndrs", "ndr", "events", "records"};

    private final String baseUrl;
    private final int maxAttempts;
    private final long baseBackoffMs;
    private final int ratePerMinute;
    private final Sleeper sleeper;
    private final Random random = new Random();
    private final Map<String, RateLimiter> limiters = new ConcurrentHashMap<String, RateLimiter>();

    public final AtomicLong requests = new AtomicLong();
    public final AtomicLong retries = new AtomicLong();
    public final AtomicLong rateLimited = new AtomicLong();
    public final AtomicLong serverErrors = new AtomicLong();
    public final AtomicLong failures = new AtomicLong();

    public TmsClient(String baseUrl, int maxAttempts, long baseBackoffMs, int ratePerMinute, Sleeper sleeper) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.maxAttempts = maxAttempts;
        this.baseBackoffMs = baseBackoffMs;
        this.ratePerMinute = ratePerMinute;
        this.sleeper = sleeper;
        // Stop the JDK from silently re-sending a POST on its own; we control retries.
        System.setProperty("sun.net.http.retryPost", "false");
    }

    public TmsClient(String baseUrl, int maxAttempts, long baseBackoffMs, int ratePerMinute) {
        this(baseUrl, maxAttempts, baseBackoffMs, ratePerMinute, new Sleeper() {
            @Override
            public void sleep(long millis) throws InterruptedException {
                Thread.sleep(millis);
            }
        });
    }

    // ---------- reads ----------

    public JsonNode get(String key, String path) throws TmsException {
        TmsResponse response = send("GET", key, path, null, null);
        if (!response.isSuccess()) {
            throw new TmsException(response.status, "GET " + path + " returned " + response.status);
        }
        return response.body;
    }

    /** Reads every page of the NDR feed (50 per page) until next_page is null. */
    public List<JsonNode> listNdrs(String key, String status, int maxPages) throws TmsException {
        List<JsonNode> all = new ArrayList<JsonNode>();
        int page = 1;
        for (int fetched = 0; fetched < maxPages; fetched++) {
            JsonNode body = get(key, "/v1/ndr?status=" + status + "&page=" + page + "&per_page=50");
            for (JsonNode item : items(body)) {
                all.add(item);
            }
            JsonNode next = body.get("next_page");
            if (next == null || next.isNull() || next.asInt(0) <= page) {
                break;
            }
            page = next.asInt();
        }
        return all;
    }

    /** Finds the NDR for one AWB, or null if the TMS has none. */
    public JsonNode findNdr(String key, String awb) throws TmsException {
        JsonNode body = get(key, "/v1/ndr?awb=" + encode(awb));
        for (JsonNode item : items(body)) {
            if (awb.equals(Json.text(item, "awb"))) {
                return item;
            }
        }
        // Some list endpoints only show open items by default, so also ask for closed ones.
        body = get(key, "/v1/ndr?status=closed&awb=" + encode(awb));
        for (JsonNode item : items(body)) {
            if (awb.equals(Json.text(item, "awb"))) {
                return item;
            }
        }
        if (body.isObject() && awb.equals(Json.text(body, "awb"))) {
            return body;
        }
        return null;
    }

    public JsonNode getShipment(String key, String awb) throws TmsException {
        return get(key, "/v1/shipments/" + encode(awb));
    }

    /** City the TMS reports for the last serviceable pincode checked on this thread, if any. */
    private final ThreadLocal<String> lastPincodeCity = new ThreadLocal<String>();

    public String lastPincodeCity() {
        return lastPincodeCity.get();
    }

    public PincodeStatus checkPincode(String key, String pincode) {
        lastPincodeCity.remove();
        try {
            TmsResponse response = send("GET", key, "/v1/pincodes/" + encode(pincode), null, null);
            if (response.status == 404 || response.status == 400 || response.status == 422) {
                return PincodeStatus.NOT_SERVICEABLE;
            }
            if (!response.isSuccess()) {
                return PincodeStatus.UNKNOWN;
            }
            String city = Json.text(response.body, "city");
            if (city != null && !city.trim().isEmpty()) {
                lastPincodeCity.set(city.trim());
            }
            for (String field : new String[] {"serviceable", "is_serviceable", "deliverable"}) {
                JsonNode flag = response.body.get(field);
                if (flag != null && flag.isBoolean()) {
                    return flag.asBoolean() ? PincodeStatus.SERVICEABLE : PincodeStatus.NOT_SERVICEABLE;
                }
            }
            return PincodeStatus.SERVICEABLE;
        } catch (TmsException e) {
            return PincodeStatus.UNKNOWN;
        }
    }

    // ---------- writes ----------

    /**
     * Sends a write with an Idempotency-Key. Returns the response even for 4xx so the caller
     * can react (for example "pincode not served"). Throws only when every retry failed.
     */
    public TmsResponse write(String key, String path, ObjectNode body, String idempotencyKey) throws TmsException {
        return send("POST", key, path, body, idempotencyKey);
    }

    /**
     * The same shipment + action + payload always gives the same key. So a retry, a second
     * "yes" from the customer, or a restart of our app can never create a second reschedule.
     */
    public static String idempotencyKey(String awb, String action, ObjectNode payload) {
        return "ndr-rescue-" + Hash.sha256(awb + "|" + action + "|" + Json.write(payload)).substring(0, 40);
    }

    // ---------- the retry loop ----------

    private TmsResponse send(String method, String key, String path, ObjectNode body, String idempotencyKey)
            throws TmsException {
        int attempt = 0;
        int rateLimitWaits = 0;
        TmsException last = new TmsException(-1, "no attempt made");
        while (attempt < maxAttempts) {
            try {
                limiter(key).acquire();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new TmsException(-1, "interrupted");
            }
            requests.incrementAndGet();
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(baseUrl + path).openConnection();
                conn.setRequestMethod(method);
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(15000);
                conn.setRequestProperty("Authorization", "Bearer " + key);
                conn.setRequestProperty("Accept", "application/json");
                if (idempotencyKey != null) {
                    conn.setRequestProperty("Idempotency-Key", idempotencyKey);
                }
                if (body != null) {
                    conn.setDoOutput(true);
                    conn.setRequestProperty("Content-Type", "application/json");
                    OutputStream out = conn.getOutputStream();
                    out.write(Json.write(body).getBytes(StandardCharsets.UTF_8));
                    out.close();
                }
                int status = conn.getResponseCode();
                String raw = readAll(status >= 400 ? conn.getErrorStream() : conn.getInputStream());
                String retryAfter = conn.getHeaderField("Retry-After");
                conn.disconnect();

                if (status == 429 && rateLimitWaits < 10) {
                    // Too many requests: wait as told. This does not use up an attempt.
                    rateLimited.incrementAndGet();
                    rateLimitWaits++;
                    pause(retryAfterMs(retryAfter));
                    continue;
                }
                if (status >= 500) {
                    serverErrors.incrementAndGet();
                    last = new TmsException(status, method + " " + stripQuery(path) + " returned " + status);
                    attempt++;
                    backoff(attempt);
                    continue;
                }
                return new TmsResponse(status, Json.parse(raw), raw);
            } catch (IOException e) {
                // Timeout or dropped connection. For a write we can't know if it was applied,
                // which is exactly why the retry carries the same Idempotency-Key.
                last = new TmsException(-1, method + " " + stripQuery(path) + " failed: " + e.getClass().getSimpleName());
                attempt++;
                backoff(attempt);
            }
        }
        failures.incrementAndGet();
        throw last;
    }

    private void backoff(int attempt) throws TmsException {
        if (attempt >= maxAttempts) {
            return;
        }
        retries.incrementAndGet();
        // 400ms, 800ms, 1.6s, 3.2s ... capped at 8s, plus up to 30% random jitter.
        long delay = Math.min(8000L, baseBackoffMs * (1L << (attempt - 1)));
        delay += (long) (delay * 0.3 * random.nextDouble());
        pause(delay);
    }

    private void pause(long millis) throws TmsException {
        try {
            sleeper.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TmsException(-1, "interrupted");
        }
    }

    private RateLimiter limiter(String key) {
        RateLimiter limiter = limiters.get(key);
        if (limiter == null) {
            limiter = new RateLimiter(ratePerMinute);
            RateLimiter existing = ((ConcurrentHashMap<String, RateLimiter>) limiters).putIfAbsent(key, limiter);
            if (existing != null) {
                limiter = existing;
            }
        }
        return limiter;
    }

    /** The list endpoints may wrap items in "data", "items" etc. This finds the array. */
    public static List<JsonNode> items(JsonNode body) {
        List<JsonNode> list = new ArrayList<JsonNode>();
        JsonNode array = null;
        if (body != null && body.isArray()) {
            array = body;
        } else if (body != null) {
            for (String field : LIST_FIELDS) {
                JsonNode candidate = body.get(field);
                if (candidate != null && candidate.isArray()) {
                    array = candidate;
                    break;
                }
            }
        }
        if (array != null) {
            for (JsonNode item : array) {
                list.add(item);
            }
        }
        return list;
    }

    private static long retryAfterMs(String header) {
        try {
            return Math.max(1, Long.parseLong(header.trim())) * 1000L;
        } catch (Exception e) {
            return 2000L;
        }
    }

    private static String readAll(InputStream in) throws IOException {
        if (in == null) {
            return "";
        }
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        while ((n = in.read(chunk)) != -1) {
            buffer.write(chunk, 0, n);
        }
        in.close();
        return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (Exception e) {
            return value;
        }
    }

    private static String stripQuery(String path) {
        int q = path.indexOf('?');
        return q < 0 ? path : path.substring(0, q);
    }
}
