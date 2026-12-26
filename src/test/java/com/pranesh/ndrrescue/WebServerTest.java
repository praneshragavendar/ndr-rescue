package com.pranesh.ndrrescue;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Clock;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.pranesh.ndrrescue.agent.Agent;
import com.pranesh.ndrrescue.brand.BrandConfigs;
import com.pranesh.ndrrescue.ops.Metrics;
import com.pranesh.ndrrescue.ops.NdrIntake;
import com.pranesh.ndrrescue.sim.FakeTms;
import com.pranesh.ndrrescue.store.ConversationStore;
import com.pranesh.ndrrescue.tms.TmsClient;
import com.pranesh.ndrrescue.util.Json;
import com.pranesh.ndrrescue.web.WebServer;

/** The contest test hooks over real HTTP, exactly as their tests call them. */
public class WebServerTest {

    private FakeTms fake;
    private WebServer web;
    private String key;
    private String base;

    @Before
    public void setUp() throws Exception {
        Clock clock = Clock.systemUTC();
        fake = new FakeTms(clock, 5);
        String tmsUrl = fake.start(0);
        key = fake.createTenant("web");
        Config config = new Config();
        config.port = 0;
        config.evalHooksEnabled = true;
        config.tmsApiKey = key;
        TmsClient tms = new TmsClient(tmsUrl, 6, 1, 0);
        ConversationStore store = new ConversationStore();
        Agent agent = new Agent(tms, store, config, clock, null, BrandConfigs.load());
        web = new WebServer(config, agent, store, tms, new Metrics(store, config, tms),
                new NdrIntake(agent, tms, store, config));
        web.start();
        base = "http://127.0.0.1:" + web.port();
    }

    @After
    public void tearDown() {
        web.stop();
        fake.stop();
    }

    @Test
    public void evalHooksRunAWholeConversation() throws Exception {
        String awb = Json.text(fake.createNdr(key, "COD_NOT_READY", null, "Meena R", "Chennai", "boAt", 999), "awb");
        JsonNode start = post("/api/eval/conversations", "{\"awb\":\"" + awb + "\",\"tms_api_key\":\"" + key + "\"}", 200);
        String id = start.path("conversation_id").asText();
        assertFalse(id.isEmpty());
        assertTrue(start.path("messages").get(0).path("text").asText().length() > 20);
        assertFalse(start.toString().contains(key));

        JsonNode reply = post("/api/eval/conversations/" + id + "/messages", "{\"text\":\"UPI link bhej do\"}", 200);
        assertTrue(reply.path("messages").size() == 1);
        post("/api/eval/conversations/" + id + "/messages", "{\"text\":\"Haan sahi hai\"}", 200);
        assertEquals("PREPAID", fake.shipment(key, awb).path("payment_mode").asText());
    }

    @Test
    public void badRequestsGetClearErrors() throws Exception {
        post("/api/eval/conversations", "{\"awb\":\"X\"}", 400);
        post("/api/eval/conversations/nope/messages", "{\"text\":\"hi\"}", 404);
        post("/api/eval/conversations", "not json", 400);
    }

    @Test
    public void consoleListsAndMetrics() throws Exception {
        String awb = Json.text(fake.createNdr(key, "ADDRESS_ISSUE", null, "Ravi P", "Pune", "Plum", 499), "awb");
        post("/api/eval/conversations", "{\"awb\":\"" + awb + "\",\"tms_api_key\":\"" + key + "\"}", 200);
        JsonNode list = get("/api/console/conversations?reason=ADDRESS_ISSUE");
        assertEquals(1, list.size());
        JsonNode metrics = get("/api/console/metrics");
        assertEquals(1, metrics.path("contacted").asInt());
        assertEquals("ok", get("/health").path("status").asText());
    }

    private JsonNode post(String path, String body, int expectedStatus) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(base + path).openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json");
        OutputStream out = conn.getOutputStream();
        out.write(body.getBytes(StandardCharsets.UTF_8));
        out.close();
        assertEquals(expectedStatus, conn.getResponseCode());
        return Json.parse(read(conn.getResponseCode() >= 400 ? conn.getErrorStream() : conn.getInputStream()));
    }

    private JsonNode get(String path) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(base + path).openConnection();
        assertEquals(200, conn.getResponseCode());
        return Json.parse(read(conn.getInputStream()));
    }

    private static String read(InputStream in) throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        while ((n = in.read(chunk)) != -1) {
            buffer.write(chunk, 0, n);
        }
        return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
    }
}
