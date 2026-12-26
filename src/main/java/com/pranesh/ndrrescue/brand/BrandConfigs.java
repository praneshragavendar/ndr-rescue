package com.pranesh.ndrrescue.brand;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.pranesh.ndrrescue.util.Json;

/** Loads brands.json: defaults, plus overrides for single brands. */
public class BrandConfigs {

    private final JsonNode defaults;
    private final Map<String, BrandConfig> cache = new HashMap<String, BrandConfig>();
    private final JsonNode brands;

    public BrandConfigs(JsonNode root) {
        this.defaults = root.path("default");
        this.brands = root.path("brands");
    }

    public static BrandConfigs load() {
        try {
            InputStream in = BrandConfigs.class.getResourceAsStream("/brands.json");
            return new BrandConfigs(Json.MAPPER.readTree(in));
        } catch (Exception e) {
            return new BrandConfigs(Json.object());
        }
    }

    public synchronized BrandConfig forBrand(String brand) {
        String key = brand == null ? "" : brand;
        BrandConfig cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        BrandConfig config = new BrandConfig();
        apply(config, defaults);
        if (brand != null) {
            apply(config, brands.path(brand));
        }
        cache.put(key, config);
        return config;
    }

    private static void apply(BrandConfig config, JsonNode node) {
        if (node == null || node.isMissingNode()) {
            return;
        }
        if (node.has("tone")) {
            config.tone = node.get("tone").asText();
        }
        if (node.has("allowed_actions")) {
            config.allowedActions.clear();
            Iterator<JsonNode> it = node.get("allowed_actions").elements();
            while (it.hasNext()) {
                config.allowedActions.add(it.next().asText());
            }
        }
        if (node.has("languages")) {
            config.languages.clear();
            Iterator<JsonNode> it = node.get("languages").elements();
            while (it.hasNext()) {
                config.languages.add(it.next().asText());
            }
        }
    }
}
