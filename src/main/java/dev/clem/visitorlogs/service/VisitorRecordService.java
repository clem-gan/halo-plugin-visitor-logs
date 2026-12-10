package dev.clem.visitorlogs.service;

import dev.clem.visitorlogs.extension.VisitorRecord;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.Metadata;
import run.halo.app.extension.ReactiveExtensionClient;

@Component
public class VisitorRecordService {

    private static final Logger log = LoggerFactory.getLogger(VisitorRecordService.class);
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final long THROTTLE_MS = 60_000L;
    private static final long ENRICH_WINDOW_MS = 20_000L;
    private static final Pattern VID_PATTERN = Pattern.compile("^v-[0-9a-f]{12}$");
    private static final Pattern SCREEN_PATTERN = Pattern.compile("^\\d{2,5}x\\d{2,5}$");

    private record RecentRecordRef(String recordName, long createdAtMs) {
    }

    public record RecordItem(
        String name,
        String ip,
        Instant visitedAt,
        String country,
        String region,
        String city,
        String isp,
        String deviceModel,
        String os,
        String browser,
        String path,
        String userAgent,
        String source,
        boolean bot,
        boolean blocked,
        boolean deviceBlocked,
        String visitorId,
        String screen
    ) {
        public static RecordItem from(VisitorRecord r, boolean blocked, boolean deviceBlocked) {
            VisitorRecord.VisitorRecordSpec s = r.getSpec();
            return new RecordItem(
                r.getMetadata().getName(),
                s.getIp(),
                s.getVisitedAt(),
                s.getCountry(),
                s.getRegion(),
                s.getCity(),
                s.getIsp(),
                s.getDeviceModel(),
                s.getOs(),
                s.getBrowser(),
                s.getPath(),
                s.getUserAgent(),
                s.getSource(),
                s.isBot(),
                blocked,
                deviceBlocked,
                s.getVisitorId(),
                s.getScreen()
            );
        }
    }

    public record RecordPage(List<RecordItem> items, long total, int page, int size) {
    }

    public record NameCount(String name, long count) {
    }

    public record StatsResponse(
        long totalVisits,
        long uniqueIps,
        long todayVisits,
        long todayUniqueIps,
        long last3DaysVisits,
        long last3DaysUniqueIps,
        long blockedIpCount,
        long blockedVisitorCount,
        long uniqueVisitors,
        List<NameCount> topCities,
        List<NameCount> topDevices
    ) {
    }

    private final ReactiveExtensionClient client;
    private final IpGeoService ipGeoService;
    private final BlockedIpService blockedIpService;
    private final BlockedVisitorService blockedVisitorService;
    private final ConcurrentHashMap<String, RecentRecordRef> recentHits = new ConcurrentHashMap<>();

    public VisitorRecordService(ReactiveExtensionClient client, IpGeoService ipGeoService,
                                BlockedIpService blockedIpService,
                                BlockedVisitorService blockedVisitorService) {
        this.client = client;
        this.ipGeoService = ipGeoService;
        this.blockedIpService = blockedIpService;
        this.blockedVisitorService = blockedVisitorService;
    }

    public void recordVisitAsync(String ip, String path, String userAgent,
                                DeviceParser.ClientHints hints, String cookieVisitorId) {
        long nowMs = System.currentTimeMillis();
        String key = ip + "|" + path;
        RecentRecordRef prev = recentHits.get(key);
        if (prev != null && (nowMs - prev.createdAtMs()) < THROTTLE_MS) {
            return;
        }
        String recordName = "visit-" + UUID.randomUUID();
        recentHits.put(key, new RecentRecordRef(recordName, nowMs));
        if (recentHits.size() > 2000) {
            recentHits.entrySet().removeIf(e -> (nowMs - e.getValue().createdAtMs()) > 600_000L);
        }

        String validVid = isValidVisitorId(cookieVisitorId) ? cookieVisitorId.trim() : "";

        Mono.fromCallable(() -> {
            DeviceParser.ParsedDevice dev = DeviceParser.parse(userAgent, hints);
            IpGeoService.GeoInfo geo = ipGeoService.lookup(ip);
            VisitorRecord record = new VisitorRecord();
            Metadata metadata = new Metadata();
            metadata.setName(recordName);
            record.setMetadata(metadata);

            VisitorRecord.VisitorRecordSpec spec = record.getSpec();
            spec.setIp(ip);
            spec.setVisitedAt(Instant.now());
            spec.setCountry(geo.country());
            spec.setRegion(geo.region());
            spec.setCity(geo.city());
            spec.setIsp(geo.isp());
            spec.setDeviceModel(dev.deviceModel());
            spec.setOs(dev.os());
            spec.setBrowser(dev.browser());
            spec.setPath(path);
            spec.setUserAgent(userAgent != null ? userAgent : "");
            spec.setSource("LIVE");
            spec.setBot(dev.bot());
            if (!validVid.isEmpty()) {
                spec.setVisitorId(validVid);
            }
            return record;
        })
        .subscribeOn(Schedulers.boundedElastic())
        .flatMap(client::create)
        .subscribe(
            saved -> {},
            err -> log.debug("Failed to record visit for {}: {}", ip, err.getMessage())
        );
    }

    public Mono<Void> enrichRecentVisit(String ip, String path, String userAgent, String visitorId,
                                        DeviceParser.ClientHints hints, String screen) {
        if (ip == null || ip.isBlank()) {
            return Mono.empty();
        }
        String validVid = isValidVisitorId(visitorId) ? visitorId.trim() : "";
        String validScreen = isValidScreen(screen) ? screen.trim() : "";
        boolean hasHints = hints != null && hints.hasUsefulHints();
        if (validVid.isEmpty() && validScreen.isEmpty() && !hasHints) {
            return Mono.empty();
        }

        String cleanPath = (path == null || path.isBlank()) ? "/" : path.trim();
        RecentRecordRef ref = recentHits.get(ip + "|" + cleanPath);
        long nowMs = System.currentTimeMillis();
        if (ref == null || (nowMs - ref.createdAtMs()) > ENRICH_WINDOW_MS) {
            return Mono.empty();
        }

        return client.fetch(VisitorRecord.class, ref.recordName())
            .flatMap(existing -> {
                VisitorRecord.VisitorRecordSpec spec = existing.getSpec();
                if (spec == null) {
                    return Mono.empty();
                }
                boolean changed = false;
                if (!validVid.isEmpty() && !validVid.equals(spec.getVisitorId())) {
                    spec.setVisitorId(validVid);
                    changed = true;
                }
                if (!validScreen.isEmpty() && !validScreen.equals(spec.getScreen())) {
                    spec.setScreen(validScreen);
                    changed = true;
                }
                if (hasHints && !spec.isBot()) {
                    String effectiveUa = (spec.getUserAgent() != null && !spec.getUserAgent().isBlank())
                        ? spec.getUserAgent()
                        : userAgent;
                    DeviceParser.ParsedDevice upgraded = DeviceParser.parse(effectiveUa, hints);
                    if (!upgraded.deviceModel().equals(spec.getDeviceModel())) {
                        spec.setDeviceModel(upgraded.deviceModel());
                        changed = true;
                    }
                    if (!upgraded.os().equals(spec.getOs())) {
                        spec.setOs(upgraded.os());
                        changed = true;
                    }
                }
                return changed ? client.update(existing).then() : Mono.empty();
            })
            .onErrorResume(err -> {
                log.debug("Failed to enrich visit {}: {}", ref.recordName(), err.getMessage());
                return Mono.empty();
            });
    }

    public Mono<RecordPage> queryPage(int page, int size, String keyword, boolean hideBots, int days) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));
        String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        Instant cutoff = days > 0
            ? LocalDate.now(ZONE).minusDays(days - 1L).atStartOfDay(ZONE).toInstant()
            : null;

        return listAllRecords()
            .map(all -> {
                List<VisitorRecord> filtered = all.stream()
                    .filter(r -> {
                        VisitorRecord.VisitorRecordSpec s = r.getSpec();
                        if (s == null) return false;
                        if (hideBots && s.isBot()) return false;
                        if (cutoff != null && (s.getVisitedAt() == null || s.getVisitedAt().isBefore(cutoff))) {
                            return false;
                        }
                        if (!kw.isEmpty()) {
                            return containsIgnoreCase(s.getIp(), kw)
                                || containsIgnoreCase(s.getCity(), kw)
                                || containsIgnoreCase(s.getCountry(), kw)
                                || containsIgnoreCase(s.getRegion(), kw)
                                || containsIgnoreCase(s.getIsp(), kw)
                                || containsIgnoreCase(s.getDeviceModel(), kw)
                                || containsIgnoreCase(s.getOs(), kw)
                                || containsIgnoreCase(s.getBrowser(), kw)
                                || containsIgnoreCase(s.getPath(), kw)
                                || containsIgnoreCase(s.getVisitorId(), kw)
                                || containsIgnoreCase(s.getScreen(), kw);
                        }
                        return true;
                    })
                    .sorted(Comparator.comparing(
                        (VisitorRecord r) -> r.getSpec().getVisitedAt(),
                        Comparator.nullsLast(Comparator.reverseOrder())
                    ))
                    .toList();

                long total = filtered.size();
                int from = Math.min((safePage - 1) * safeSize, filtered.size());
                int to = Math.min(from + safeSize, filtered.size());
                List<RecordItem> items = filtered.subList(from, to).stream()
                    .map(r -> RecordItem.from(
                        r,
                        blockedIpService.isBlocked(r.getSpec().getIp()),
                        blockedVisitorService.isBlocked(r.getSpec().getVisitorId())
                    ))
                    .toList();
                return new RecordPage(items, total, safePage, safeSize);
            });
    }

    public Mono<StatsResponse> computeStats(boolean hideBots) {
        LocalDate today = LocalDate.now(ZONE);
        Instant todayStart = today.atStartOfDay(ZONE).toInstant();
        Instant threeDaysStart = today.minusDays(2).atStartOfDay(ZONE).toInstant();

        return listAllRecords().map(all -> {
            long totalVisits = 0;
            Set<String> allIps = new HashSet<>();
            Set<String> visitorIds = new HashSet<>();
            long todayVisits = 0;
            Set<String> todayIps = new HashSet<>();
            long last3Visits = 0;
            Set<String> last3Ips = new HashSet<>();
            Map<String, Long> cityCounts = new LinkedHashMap<>();
            Map<String, Long> deviceCounts = new LinkedHashMap<>();

            for (VisitorRecord r : all) {
                VisitorRecord.VisitorRecordSpec s = r.getSpec();
                if (s == null) continue;
                if (hideBots && s.isBot()) continue;

                totalVisits++;
                if (s.getIp() != null && !s.getIp().isBlank()) {
                    allIps.add(s.getIp());
                }
                if (s.getVisitorId() != null && !s.getVisitorId().isBlank()) {
                    visitorIds.add(s.getVisitorId());
                }
                Instant ts = s.getVisitedAt();
                if (ts != null) {
                    if (!ts.isBefore(todayStart)) {
                        todayVisits++;
                        if (s.getIp() != null) todayIps.add(s.getIp());
                    }
                    if (!ts.isBefore(threeDaysStart)) {
                        last3Visits++;
                        if (s.getIp() != null) last3Ips.add(s.getIp());
                    }
                }
                String city = (s.getCity() == null || s.getCity().isBlank()) ? "未知" : s.getCity();
                cityCounts.merge(city, 1L, Long::sum);

                String dev = (s.getDeviceModel() == null || s.getDeviceModel().isBlank()) ? "未知设备" : s.getDeviceModel();
                deviceCounts.merge(dev, 1L, Long::sum);
            }

            List<NameCount> topCities = cityCounts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(5)
                .map(e -> new NameCount(e.getKey(), e.getValue()))
                .toList();
            List<NameCount> topDevices = deviceCounts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(5)
                .map(e -> new NameCount(e.getKey(), e.getValue()))
                .toList();

            return new StatsResponse(
                totalVisits,
                allIps.size(),
                todayVisits,
                todayIps.size(),
                last3Visits,
                last3Ips.size(),
                blockedIpService.blockedCount(),
                blockedVisitorService.blockedCount(),
                visitorIds.size(),
                topCities,
                topDevices
            );
        });
    }

    public Mono<Void> deleteRecord(String name) {
        return client.fetch(VisitorRecord.class, name)
            .flatMap(client::delete)
            .then();
    }

    public Mono<Long> clearAll() {
        return client.listAll(VisitorRecord.class, ListOptions.builder().build(), Sort.unsorted())
            .flatMap(r -> client.delete(r).thenReturn(1L), 8)
            .reduce(0L, Long::sum);
    }

    private Mono<List<VisitorRecord>> listAllRecords() {
        Flux<VisitorRecord> flux = client.listAll(VisitorRecord.class, ListOptions.builder().build(), Sort.unsorted());
        return flux.collectList();
    }

    private static boolean containsIgnoreCase(String value, String kw) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(kw);
    }

    public static boolean isValidVisitorId(String vid) {
        return vid != null && VID_PATTERN.matcher(vid.trim()).matches();
    }

    public static boolean isValidScreen(String screen) {
        return screen != null && SCREEN_PATTERN.matcher(screen.trim()).matches();
    }
}
