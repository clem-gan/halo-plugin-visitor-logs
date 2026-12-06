package dev.clem.visitorlogs.service;

import dev.clem.visitorlogs.extension.BlockedIp;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.Metadata;
import run.halo.app.extension.ReactiveExtensionClient;

@Component
public class BlockedIpService {

    private static final Logger log = LoggerFactory.getLogger(BlockedIpService.class);
    private static final Pattern IPV4_PATTERN = Pattern.compile("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$");
    private static final Pattern IPV6_PATTERN = Pattern.compile("^[0-9a-fA-F:]+$");

    public record BlockedIpItem(
        String name,
        String ip,
        String reason,
        String city,
        String deviceModel,
        Instant blockedAt
    ) {
        public static BlockedIpItem from(BlockedIp ext) {
            BlockedIp.BlockedIpSpec s = ext.getSpec();
            return new BlockedIpItem(
                ext.getMetadata().getName(),
                s.getIp(),
                s.getReason(),
                s.getCity(),
                s.getDeviceModel(),
                s.getBlockedAt()
            );
        }
    }

    private final ReactiveExtensionClient client;
    private final IpGeoService ipGeoService;
    private final Set<String> blockedSet = ConcurrentHashMap.newKeySet();

    public BlockedIpService(ReactiveExtensionClient client, IpGeoService ipGeoService) {
        this.client = client;
        this.ipGeoService = ipGeoService;
    }

    public void loadCache() {
        try {
            List<BlockedIp> all = client.listAll(BlockedIp.class, ListOptions.builder().build(), Sort.unsorted())
                .collectList()
                .block(Duration.ofSeconds(5));
            syncCache(all);
        } catch (Exception e) {
            log.warn("Synchronous blocked IP cache load fell back to async: {}", e.getMessage());
            client.listAll(BlockedIp.class, ListOptions.builder().build(), Sort.unsorted())
                .collectList()
                .subscribe(this::syncCache, err -> log.warn("Failed to load blocked IP cache: {}", err.getMessage()));
        }
    }

    public void clearCache() {
        blockedSet.clear();
    }

    public boolean isBlocked(String ip) {
        if (ip == null || ip.isBlank()) {
            return false;
        }
        return blockedSet.contains(normalizeIp(ip));
    }

    public long blockedCount() {
        return blockedSet.size();
    }

    public Mono<List<BlockedIpItem>> listBlocked() {
        return client.listAll(BlockedIp.class, ListOptions.builder().build(), Sort.unsorted())
            .collectList()
            .map(list -> {
                syncCache(list);
                return list.stream()
                    .filter(b -> b.getSpec() != null && b.getSpec().getIp() != null)
                    .sorted(Comparator.comparing(
                        (BlockedIp b) -> b.getSpec().getBlockedAt(),
                        Comparator.nullsLast(Comparator.reverseOrder())
                    ))
                    .map(BlockedIpItem::from)
                    .toList();
            });
    }

    public Mono<BlockedIpItem> blockIp(String rawIp, String reason, String city, String deviceModel, String callerIp) {
        String ip = normalizeIp(rawIp);
        if (!isValidIp(ip)) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入有效的 IPv4 或 IPv6 地址"));
        }
        if (isLoopback(ip)) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "不能拉黑本地回环地址"));
        }
        String normalizedCaller = normalizeIp(callerIp);
        if (!normalizedCaller.isEmpty() && ip.equals(normalizedCaller)) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "不能拉黑当前管理端正在使用的 IP"));
        }

        String cleanReason = (reason == null || reason.isBlank()) ? "手动拉黑" : reason.trim();
        String cleanDevice = deviceModel == null ? "" : deviceModel.trim();
        String extName = toExtensionName(ip);

        Mono<String> resolvedCityMono = (city != null && !city.isBlank())
            ? Mono.just(city.trim())
            : Mono.fromCallable(() -> ipGeoService.lookup(ip).city())
                .subscribeOn(Schedulers.boundedElastic())
                .onErrorReturn("未知");

        return resolvedCityMono.flatMap(resolvedCity ->
            client.fetch(BlockedIp.class, extName)
                .flatMap(existing -> {
                    BlockedIp.BlockedIpSpec spec = existing.getSpec();
                    spec.setIp(ip);
                    spec.setReason(cleanReason);
                    if (resolvedCity != null && !resolvedCity.isBlank()) {
                        spec.setCity(resolvedCity);
                    }
                    if (!cleanDevice.isEmpty()) {
                        spec.setDeviceModel(cleanDevice);
                    }
                    spec.setBlockedAt(Instant.now());
                    return client.update(existing);
                })
                .switchIfEmpty(Mono.defer(() -> {
                    BlockedIp created = new BlockedIp();
                    Metadata metadata = new Metadata();
                    metadata.setName(extName);
                    created.setMetadata(metadata);
                    BlockedIp.BlockedIpSpec spec = created.getSpec();
                    spec.setIp(ip);
                    spec.setReason(cleanReason);
                    spec.setCity(resolvedCity != null && !resolvedCity.isBlank() ? resolvedCity : "未知");
                    spec.setDeviceModel(cleanDevice);
                    spec.setBlockedAt(Instant.now());
                    return client.create(created);
                }))
        )
        .doOnSuccess(saved -> blockedSet.add(ip))
        .map(BlockedIpItem::from);
    }

    public Mono<Void> unblockIp(String rawIpOrName) {
        String clean = normalizeIp(rawIpOrName);
        if (clean.isEmpty()) {
            return Mono.empty();
        }
        String extName = clean.startsWith("ip-") ? clean : toExtensionName(clean);
        blockedSet.remove(clean);
        return client.fetch(BlockedIp.class, extName)
            .flatMap(existing -> {
                if (existing.getSpec() != null && existing.getSpec().getIp() != null) {
                    blockedSet.remove(normalizeIp(existing.getSpec().getIp()));
                }
                return client.delete(existing);
            })
            .then();
    }

    private void syncCache(List<BlockedIp> list) {
        if (list == null) {
            return;
        }
        Set<String> fresh = new HashSet<>();
        for (BlockedIp b : list) {
            if (b.getSpec() != null && b.getSpec().getIp() != null && !b.getSpec().getIp().isBlank()) {
                fresh.add(normalizeIp(b.getSpec().getIp()));
            }
        }
        blockedSet.clear();
        blockedSet.addAll(fresh);
    }

    public static String normalizeIp(String raw) {
        if (raw == null) {
            return "";
        }
        String ip = raw.trim();
        if (ip.startsWith("[") && ip.endsWith("]") && ip.length() > 2) {
            ip = ip.substring(1, ip.length() - 1);
        }
        if (ip.startsWith("::ffff:")) {
            ip = ip.substring(7);
        }
        return ip;
    }

    public static String toExtensionName(String ip) {
        String norm = normalizeIp(ip).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
        norm = norm.replaceAll("^-+|-+$", "");
        return "ip-" + (norm.isEmpty() ? "unknown" : norm);
    }

    private static boolean isValidIp(String ip) {
        if (ip == null || ip.isBlank()) {
            return false;
        }
        var m = IPV4_PATTERN.matcher(ip);
        if (m.matches()) {
            for (int i = 1; i <= 4; i++) {
                int octet = Integer.parseInt(m.group(i));
                if (octet < 0 || octet > 255) {
                    return false;
                }
            }
            return true;
        }
        return ip.contains(":") && IPV6_PATTERN.matcher(ip).matches() && ip.length() <= 64;
    }

    private static boolean isLoopback(String ip) {
        return "127.0.0.1".equals(ip) || "::1".equals(ip) || "0:0:0:0:0:0:0:1".equals(ip);
    }
}
