package com.pranesh.ndrrescue;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.pranesh.ndrrescue.sim.FakeTms;
import com.pranesh.ndrrescue.tms.TmsClient;
import com.pranesh.ndrrescue.tms.TmsException;
import com.pranesh.ndrrescue.util.Json;
import com.sun.net.httpserver.HttpServer;

public class TmsClientTest {

    private final List<Long> sleeps = new ArrayList<Long>();
    private final TmsClient.Sleeper recordSleeps = new TmsClient.Sleeper() {
        @Override
        public void sleep(long millis) {
            sleeps.add(millis);
        }
    };

    @Test
    public void readsEveryPage() throws Exception {
        FakeTms fake = new FakeTms(Clock.systemUTC(), 3);
        String base = fake.start(0);
        String key = fake.createTenant("t");
        for (int i = 0; i < 120; i++) {
            fake.createNdr(key, "CUSTOMER_NOT_REACHABLE", null, "A B", "Pune", "Plum", 100);
        }
        TmsClient client = new TmsClient(base, 5, 1, 0, recordSleeps);
        List<JsonNode> all = client.listNdrs(key, "open", 10);
        assertEquals(120, all.size());
        assertTrue(client.requests.get() >= 3);
        fake.stop();
    }

    @Test
    public void retries500sWithGrowingBackoffThenGivesUp() throws Exception {
        HttpServer server = server(new int[] {500, 500, 500, 500, 500, 500});
        TmsClient client = new TmsClient(url(server), 4, 100, 0, recordSleeps);
        try {
            client.get("k", "/v1/shipments/X");
            fail("should throw after 4 attempts");
        } catch (TmsException e) {
            assertEquals(500, e.getStatus());
        }
        assertEquals(3, sleeps.size());
        assertTrue(sleeps.get(1) >= 200 && sleeps.get(2) >= 400);
        server.stop(0);
    }

    @Test
    public void waitsOnRateLimitWithoutUsingUpRetries() throws Exception {
        HttpServer server = server(new int[] {429, 429, 500, 200});
        TmsClient client = new TmsClient(url(server), 2, 1, 0, recordSleeps);
        JsonNode body = client.get("k", "/v1/shipments/X");
        assertEquals("ok", Json.text(body, "status"));
        assertEquals(Long.valueOf(3000), sleeps.get(0));
        assertEquals(2, client.rateLimited.get());
        server.stop(0);
    }

    @Test
    public void sameChangeAlwaysGetsTheSameIdempotencyKey() {
        String a = TmsClient.idempotencyKey("AWB1", "reattempt", Json.object().put("date", "2026-12-29").put("slot", "evening"));
        String b = TmsClient.idempotencyKey("AWB1", "reattempt", Json.object().put("date", "2026-12-29").put("slot", "evening"));
        String c = TmsClient.idempotencyKey("AWB1", "reattempt", Json.object().put("date", "2026-12-29").put("slot", "morning"));
        assertEquals(a, b);
        assertTrue(!a.equals(c));
    }

    /** A tiny server that answers with the given statuses in order (then 200). */
    private static HttpServer server(final int[] statuses) throws Exception {
        final AtomicInteger call = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            int n = call.getAndIncrement();
            int status = n < statuses.length ? statuses[n] : 200;
            byte[] body = (status == 200 ? "{\"status\":\"ok\"}" : "{\"error\":\"x\"}").getBytes(StandardCharsets.UTF_8);
            if (status == 429) {
                exchange.getResponseHeaders().set("Retry-After", "3");
            }
            exchange.sendResponseHeaders(status, body.length);
            OutputStream out = exchange.getResponseBody();
            out.write(body);
            out.close();
        });
        server.start();
        return server;
    }

    private static String url(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }
}
