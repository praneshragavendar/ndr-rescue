package com.pranesh.ndrrescue;

/** All settings, read from environment variables. Fields are public so tests can change them. */
public class Config {

    public int port = 8080;
    public String tmsBaseUrl = "https://d2fx6o52qv8n2b.cloudfront.net";
    /** Our own TMS key, used for polling, the webhook and demo NDRs. Optional. */
    public String tmsApiKey;
    public boolean evalHooksEnabled = false;

    public int tmsMaxAttempts = 6;
    public long tmsBaseBackoffMs = 400;
    public int tmsRateLimitPerMinute = 30;

    /** Gemini key. Without it the agent uses rules only. */
    public String llmApiKey;
    public String llmModel = "gemini-2.5-flash";
    public String llmBaseUrl = "https://generativelanguage.googleapis.com";
    /** Rough price per 1,000 LLM tokens in rupees, for the cost-per-rescue metric. */
    public double llmCostPer1kTokensInr = 0.03;
    /** Cost of one customer conversation on the messaging channel, in rupees. 0 for the web chat. */
    public double channelCostPerConversationInr = 0.0;

    public long reminderAfterSeconds = 30 * 60;
    public long handoffAfterSeconds = 60 * 60;

    public boolean pollEnabled = true;
    public long pollSeconds = 120;
    public int pollMaxNew = 25;

    /** If set, the ops console API needs this token. */
    public String consoleToken;
    public String opsContact = "the Dellivery help desk";

    public static Config fromEnv() {
        Config c = new Config();
        c.port = intEnv("PORT", c.port);
        c.tmsBaseUrl = env("TMS_BASE_URL", c.tmsBaseUrl);
        c.tmsApiKey = env("TMS_API_KEY", null);
        c.evalHooksEnabled = boolEnv("EVAL_HOOKS_ENABLED", false);
        c.tmsMaxAttempts = intEnv("TMS_MAX_ATTEMPTS", c.tmsMaxAttempts);
        c.tmsBaseBackoffMs = longEnv("TMS_BASE_BACKOFF_MS", c.tmsBaseBackoffMs);
        c.tmsRateLimitPerMinute = intEnv("TMS_RATE_LIMIT_PER_MINUTE", c.tmsRateLimitPerMinute);
        c.llmApiKey = env("GEMINI_API_KEY", null);
        c.llmModel = env("LLM_MODEL", c.llmModel);
        c.llmBaseUrl = env("LLM_BASE_URL", c.llmBaseUrl);
        c.llmCostPer1kTokensInr = doubleEnv("LLM_COST_PER_1K_TOKENS_INR", c.llmCostPer1kTokensInr);
        c.channelCostPerConversationInr =
                doubleEnv("CHANNEL_COST_PER_CONVERSATION_INR", c.channelCostPerConversationInr);
        c.reminderAfterSeconds = longEnv("REMINDER_AFTER_SECONDS", c.reminderAfterSeconds);
        c.handoffAfterSeconds = longEnv("HANDOFF_AFTER_SECONDS", c.handoffAfterSeconds);
        c.pollEnabled = boolEnv("POLL_ENABLED", c.pollEnabled);
        c.pollSeconds = longEnv("POLL_SECONDS", c.pollSeconds);
        c.pollMaxNew = intEnv("POLL_MAX_NEW", c.pollMaxNew);
        c.consoleToken = env("CONSOLE_TOKEN", null);
        c.opsContact = env("OPS_CONTACT", c.opsContact);
        return c;
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return (value == null || value.trim().isEmpty()) ? fallback : value.trim();
    }

    private static int intEnv(String name, int fallback) {
        String value = env(name, null);
        return value == null ? fallback : Integer.parseInt(value);
    }

    private static long longEnv(String name, long fallback) {
        String value = env(name, null);
        return value == null ? fallback : Long.parseLong(value);
    }

    private static double doubleEnv(String name, double fallback) {
        String value = env(name, null);
        return value == null ? fallback : Double.parseDouble(value);
    }

    private static boolean boolEnv(String name, boolean fallback) {
        String value = env(name, null);
        return value == null ? fallback : Boolean.parseBoolean(value);
    }
}
