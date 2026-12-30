package com.MessTech.client.nanocoretalk;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class TalkSettings {

    static final List<String> LEVELS = Arrays
        .asList("none", "minimal", "low", "medium", "high", "xhigh", "max", "ultra");
    static final String AUTO = "auto";
    String baseUrl = "";
    String apiKey = "";
    String model = "";
    boolean responses;
    boolean cache = true;
    List<String> levels = new ArrayList<>(LEVELS);
    String defaultEffort = AUTO;

    TalkSettings() {}

    TalkSettings(TalkSettings from) {
        baseUrl = from.baseUrl;
        apiKey = from.apiKey;
        model = from.model;
        responses = from.responses;
        cache = from.cache;
        levels = new ArrayList<>(from.levels);
        defaultEffort = from.defaultEffort;
    }

    void toggle(String level) {
        if (!levels.remove(level)) levels.add(level);
        if (!levels.contains(defaultEffort)) defaultEffort = AUTO;
    }

    String next(String current) {
        for (int i = LEVELS.indexOf(current) + 1; i < LEVELS.size(); i++) {
            if (levels.contains(LEVELS.get(i))) return LEVELS.get(i);
        }
        return AUTO;
    }

    boolean valid() {
        if (model == null || model.trim()
            .isEmpty()
            || apiKey == null
            || !apiKey.matches("[!-~]*")
            || levels == null
            || !LEVELS.containsAll(levels)
            || !(AUTO.equals(defaultEffort) || levels.contains(defaultEffort))) return false;
        try {
            endpoint();
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    URI endpoint() {
        if (baseUrl == null) throw new IllegalArgumentException();
        URI base = URI.create(baseUrl);
        String host = base.getHost();
        boolean loopback = "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "[::1]".equals(host);
        if (host == null || base.getRawUserInfo() != null
            || base.getRawQuery() != null
            || base.getRawFragment() != null
            || !("https".equalsIgnoreCase(base.getScheme()) || loopback && "http".equalsIgnoreCase(base.getScheme()))) {
            throw new IllegalArgumentException();
        }
        String root = baseUrl.replaceFirst("/+$", "");
        if (URI.create(root)
            .getPath()
            .isEmpty()) root += "/v1";
        root = root.replaceFirst("/(chat/completions|responses)$", "");
        return URI.create(root + (responses ? "/responses" : "/chat/completions"));
    }
}
