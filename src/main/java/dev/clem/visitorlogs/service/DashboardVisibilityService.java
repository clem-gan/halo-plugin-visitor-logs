package dev.clem.visitorlogs.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ConfigMap;
import run.halo.app.extension.Metadata;
import run.halo.app.extension.ReactiveExtensionClient;

@Component
public class DashboardVisibilityService {

    public static final String WIDGET_ID = "visitor-logs-recent-visitors";
    private static final List<String> BREAKPOINTS = List.of("lg", "md", "sm", "xs");

    public record VisibilityResponse(boolean enabled) {
    }

    private final ReactiveExtensionClient client;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public DashboardVisibilityService(ReactiveExtensionClient client) {
        this.client = client;
    }

    public Mono<VisibilityResponse> getVisibility(String username) {
        String cmName = "user-preferences-" + username;
        return client.fetch(ConfigMap.class, cmName)
            .map(cm -> new VisibilityResponse(hasWidget(cm)))
            .defaultIfEmpty(new VisibilityResponse(false));
    }

    public Mono<VisibilityResponse> setVisibility(String username, boolean enabled) {
        String cmName = "user-preferences-" + username;
        return client.fetch(ConfigMap.class, cmName)
            .flatMap(cm -> updateConfigMap(cm, enabled).flatMap(client::update))
            .switchIfEmpty(Mono.defer(() -> {
                ConfigMap created = new ConfigMap();
                Metadata meta = new Metadata();
                meta.setName(cmName);
                created.setMetadata(meta);
                created.setData(new LinkedHashMap<>());
                return updateConfigMap(created, enabled).flatMap(client::create);
            }))
            .map(cm -> new VisibilityResponse(hasWidget(cm)));
    }

    private Mono<ConfigMap> updateConfigMap(ConfigMap cm, boolean enabled) {
        return Mono.fromCallable(() -> {
            Map<String, String> data = cm.getData();
            if (data == null) {
                data = new LinkedHashMap<>();
                cm.setData(data);
            }
            Map<String, List<Map<String, Object>>> widgets = parseWidgets(data.get("dashboard-widgets"));
            if (enabled) {
                for (String bp : BREAKPOINTS) {
                    List<Map<String, Object>> arr = widgets.computeIfAbsent(bp, k -> new ArrayList<>());
                    boolean exists = arr.stream().anyMatch(item -> WIDGET_ID.equals(item.get("id")));
                    if (!exists) {
                        int maxY = 0;
                        for (Map<String, Object> item : arr) {
                            int y = asInt(item.get("y"), 0);
                            int h = asInt(item.get("h"), 0);
                            maxY = Math.max(maxY, y + h);
                        }
                        int cols = ("lg".equals(bp) || "md".equals(bp)) ? 12 : 6;
                        Map<String, Object> entry = new LinkedHashMap<>();
                        entry.put("i", UUID.randomUUID().toString());
                        entry.put("x", 0);
                        entry.put("y", maxY);
                        entry.put("w", cols);
                        entry.put("h", 9);
                        entry.put("minW", cols == 12 ? 6 : 4);
                        entry.put("minH", 5);
                        entry.put("maxW", cols);
                        entry.put("maxH", 14);
                        entry.put("id", WIDGET_ID);
                        Map<String, Object> cfg = new LinkedHashMap<>();
                        cfg.put("title", "网站访客记录");
                        cfg.put("limit", 15);
                        cfg.put("hideBots", false);
                        cfg.put("showVisitorId", true);
                        entry.put("config", cfg);
                        entry.put("moved", false);
                        arr.add(entry);
                    }
                }
            } else {
                for (String bp : BREAKPOINTS) {
                    List<Map<String, Object>> arr = widgets.get(bp);
                    if (arr != null) {
                        arr.removeIf(item -> WIDGET_ID.equals(item.get("id")));
                    }
                }
            }
            data.put("dashboard-widgets", objectMapper.writeValueAsString(widgets));
            return cm;
        });
    }

    private boolean hasWidget(ConfigMap cm) {
        if (cm == null || cm.getData() == null) {
            return false;
        }
        Map<String, List<Map<String, Object>>> widgets = parseWidgets(cm.getData().get("dashboard-widgets"));
        for (String bp : BREAKPOINTS) {
            List<Map<String, Object>> arr = widgets.get(bp);
            if (arr != null && arr.stream().anyMatch(item -> WIDGET_ID.equals(item.get("id")))) {
                return true;
            }
        }
        return false;
    }

    private Map<String, List<Map<String, Object>>> parseWidgets(String raw) {
        if (raw == null || raw.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, List<Map<String, Object>>> parsed = objectMapper.readValue(
                raw, new TypeReference<Map<String, List<Map<String, Object>>>>() {});
            return parsed != null ? parsed : new LinkedHashMap<>();
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    private static int asInt(Object value, int def) {
        if (value instanceof Number n) {
            return n.intValue();
        }
        if (value != null) {
            try {
                return Integer.parseInt(value.toString());
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }
}
