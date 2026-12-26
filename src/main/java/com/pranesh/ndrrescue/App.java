package com.pranesh.ndrrescue;

import java.time.Clock;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import com.pranesh.ndrrescue.agent.Agent;
import com.pranesh.ndrrescue.agent.GeminiClassifier;
import com.pranesh.ndrrescue.agent.LlmClassifier;
import com.pranesh.ndrrescue.brand.BrandConfigs;
import com.pranesh.ndrrescue.ops.Metrics;
import com.pranesh.ndrrescue.ops.NdrIntake;
import com.pranesh.ndrrescue.sim.FakeTms;
import com.pranesh.ndrrescue.store.ConversationStore;
import com.pranesh.ndrrescue.tms.TmsClient;
import com.pranesh.ndrrescue.web.WebServer;

/**
 * Starts the service.
 *   java -jar ndr-rescue.jar                       uses the real TMS sandbox (TMS_BASE_URL)
 *   java -jar ndr-rescue.jar --fake-tms [ndrs.jsonl]   runs against a local fake TMS, no network needed
 */
public final class App {

    private static final Logger LOG = Logger.getLogger(App.class.getName());

    private App() {
    }

    public static void main(String[] args) throws Exception {
        Config config = Config.fromEnv();
        Clock clock = Clock.systemUTC();

        if (args.length > 0 && args[0].equals("--fake-tms")) {
            FakeTms fake = new FakeTms(clock, 42);
            if (args.length > 1) {
                fake.seedFromFile(args[1]);
            }
            config.tmsBaseUrl = fake.start(0);
            if (config.tmsApiKey == null) {
                config.tmsApiKey = fake.createTenant("local");
            }
            config.evalHooksEnabled = true;
            config.tmsRateLimitPerMinute = 0;
            LOG.info("Using a local fake TMS at " + config.tmsBaseUrl);
        }

        TmsClient tms = new TmsClient(config.tmsBaseUrl, config.tmsMaxAttempts, config.tmsBaseBackoffMs,
                config.tmsRateLimitPerMinute);
        LlmClassifier llm = config.llmApiKey == null ? null
                : new GeminiClassifier(config.llmApiKey, config.llmModel, config.llmBaseUrl);
        ConversationStore store = new ConversationStore();
        Agent agent = new Agent(tms, store, config, clock, llm, BrandConfigs.load());
        Metrics metrics = new Metrics(store, config, tms);
        NdrIntake intake = new NdrIntake(agent, tms, store, config);
        WebServer web = new WebServer(config, agent, store, tms, metrics, intake);
        web.start();

        ScheduledExecutorService jobs = Executors.newScheduledThreadPool(2);
        jobs.scheduleWithFixedDelay(() -> {
            try {
                agent.tick();
            } catch (Exception e) {
                LOG.warning("Reminder job failed: " + e.getMessage());
            }
        }, 15, 15, TimeUnit.SECONDS);
        if (config.pollEnabled && config.tmsApiKey != null) {
            jobs.scheduleWithFixedDelay(() -> {
                try {
                    intake.pollOnce();
                } catch (Exception e) {
                    LOG.warning("Polling job failed: " + e.getMessage());
                }
            }, 5, config.pollSeconds, TimeUnit.SECONDS);
        }
        LOG.info("NDR Rescue listening on port " + web.port() + " (eval hooks "
                + (config.evalHooksEnabled ? "on" : "off") + ", LLM " + (llm == null ? "off" : "on") + ")");
    }
}
