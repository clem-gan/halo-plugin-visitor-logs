package dev.clem.visitorlogs.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class IpGeoService {

    private static final Logger log = LoggerFactory.getLogger(IpGeoService.class);
    private static final Path CACHE_PATH = Path.of("/home/halo/.halo2/visitor-logs-geo-cache.json");

    public record GeoInfo(String country, String region, String city, String isp) {
    }

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(4))
        .build();
    private final ConcurrentHashMap<String, GeoInfo> cache = new ConcurrentHashMap<>();
    private final Object rateLock = new Object();
    private long lastQueryAtMs = 0L;

    public IpGeoService() {
        loadCache();
    }

    public GeoInfo lookup(String ip) {
        if (ip == null || ip.isBlank()) {
            return new GeoInfo("", "", "未知", "");
        }
        String cleanIp = ip.trim();
        if (isPrivateOrLoopback(cleanIp)) {
            return new GeoInfo("本地", "", "内网 IP", "");
        }
        GeoInfo cached = cache.get(cleanIp);
        if (cached != null && cached.city() != null && !cached.city().isBlank()) {
            return cached;
        }
        GeoInfo fetched = queryIpApi(cleanIp);
        if (fetched != null) {
            cache.put(cleanIp, fetched);
            saveCacheSafe();
            return fetched;
        }
        return cached != null ? cached : new GeoInfo("", "", "未知", "");
    }

    private GeoInfo queryIpApi(String ip) {
        synchronized (rateLock) {
            long now = System.currentTimeMillis();
            long wait = 1500L - (now - lastQueryAtMs);
            if (wait > 0) {
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            lastQueryAtMs = System.currentTimeMillis();
            try {
                HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("http://ip-api.com/json/" + ip + "?lang=zh-CN&fields=status,country,regionName,city,isp"))
                    .timeout(Duration.ofSeconds(5))
                    .GET()
                    .build();
                HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
                if (resp.statusCode() != 200) {
                    return null;
                }
                JsonNode root = objectMapper.readTree(resp.body());
                if (!"success".equals(root.path("status").asText())) {
                    return null;
                }
                String country = root.path("country").asText("").trim();
                String region = root.path("regionName").asText("").trim();
                String rawCity = root.path("city").asText("").trim();
                String isp = root.path("isp").asText("").trim();
                String displayCity = formatDisplayCity(country, region, rawCity);
                return new GeoInfo(country, region, displayCity, isp);
            } catch (Exception e) {
                log.debug("Geo lookup failed for {}: {}", ip, e.getMessage());
                return null;
            }
        }
    }

    public static String formatDisplayCity(String country, String region, String rawCity) {
        String c = country == null ? "" : country.trim();
        String r = region == null ? "" : region.trim();
        String ct = rawCity == null ? "" : rawCity.trim();
        if ("中国".equals(c)) {
            if (!r.isEmpty() && !ct.isEmpty()) {
                String rNorm = r.replaceAll("[省市]$", "");
                String cNorm = ct.replaceAll("[省市]$", "");
                if (rNorm.equals(cNorm)) {
                    return ct;
                }
                return r + " · " + ct;
            }
            if (!ct.isEmpty()) return ct;
            if (!r.isEmpty()) return r;
            return "中国";
        }
        if ("香港".equals(c) || "澳门".equals(c) || "台湾".equals(c)) {
            if (!ct.isEmpty() && !ct.equals(c)) {
                return c + " · " + ct;
            }
            return c;
        }
        if (!c.isEmpty()) {
            if (!ct.isEmpty()) return c + " · " + ct;
            if (!r.isEmpty()) return c + " · " + r;
            return c;
        }
        if (!ct.isEmpty()) return ct;
        if (!r.isEmpty()) return r;
        return "未知";
    }

    private static boolean isPrivateOrLoopback(String ip) {
        try {
            InetAddress addr = InetAddress.getByName(ip);
            return addr.isLoopbackAddress() || addr.isSiteLocalAddress() || addr.isLinkLocalAddress()
                || addr.isAnyLocalAddress();
        } catch (Exception e) {
            return false;
        }
    }

    private void loadCache() {
        try {
            if (Files.exists(CACHE_PATH)) {
                Map<String, GeoInfo> loaded = objectMapper.readValue(
                    CACHE_PATH.toFile(), new TypeReference<Map<String, GeoInfo>>() {});
                if (loaded != null) {
                    cache.putAll(loaded);
                }
            }
        } catch (Exception e) {
            log.warn("Failed to load geo cache: {}", e.getMessage());
        }
    }

    private synchronized void saveCacheSafe() {
        try {
            Path parent = CACHE_PATH.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tmp = CACHE_PATH.resolveSibling(CACHE_PATH.getFileName() + ".tmp");
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(), cache);
            Files.move(tmp, CACHE_PATH, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception e) {
            log.debug("Failed to save geo cache: {}", e.getMessage());
        }
    }
}
