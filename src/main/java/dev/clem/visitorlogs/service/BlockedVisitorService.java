package dev.clem.visitorlogs.service;

import dev.clem.visitorlogs.extension.BlockedVisitor;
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
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.Metadata;
import run.halo.app.extension.ReactiveExtensionClient;

@Component
public class BlockedVisitorService {

    private static final Logger log = LoggerFactory.getLogger(BlockedVisitorService.class);
    private static final Pattern VID_PATTERN = Pattern.compile("^v-[0-9a-f]{12}$");

    public record BlockedVisitorItem(
        String name,
        String visitorId,
        String reason,
        String lastIp,
        String city,
        String deviceModel,
        String os,
        String browser,
        String screen,
        Instant blockedAt
    ) {
        public static BlockedVisitorItem from(BlockedVisitor ext) {
            BlockedVisitor.BlockedVisitorSpec s = ext.getSpec();
            return new BlockedVisitorItem(
                ext.getMetadata().getName(),
                s.getVisitorId(),
                s.getReason(),
                s.getLastIp(),
                s.getCity(),
                s.getDeviceModel(),
                s.getOs(),
                s.getBrowser(),
                s.getScreen(),
                s.getBlockedAt()
            );
        }
    }

    private final ReactiveExtensionClient client;
    private final Set<String> blockedSet = ConcurrentHashMap.newKeySet();

    public BlockedVisitorService(ReactiveExtensionClient client) {
        this.client = client;
    }

    public void loadCache() {
        try {
            List<BlockedVisitor> all = client.listAll(BlockedVisitor.class, ListOptions.builder().build(), Sort.unsorted())
                .collectList()
                .block(Duration.ofSeconds(5));
            syncCache(all);
        } catch (Exception e) {
            log.warn("Synchronous blocked visitor cache load fell back to async: {}", e.getMessage());
            client.listAll(BlockedVisitor.class, ListOptions.builder().build(), Sort.unsorted())
                .collectList()
                .subscribe(this::syncCache, err -> log.warn("Failed to load blocked visitor cache: {}", err.getMessage()));
        }
    }

    public void clearCache() {
        blockedSet.clear();
    }

    public boolean isBlocked(String visitorId) {
        String vid = normalizeVisitorId(visitorId);
        if (vid.isEmpty()) {
            return false;
        }
        return blockedSet.contains(vid);
    }

    public long blockedCount() {
        return blockedSet.size();
    }

    public Mono<List<BlockedVisitorItem>> listBlocked() {
        return client.listAll(BlockedVisitor.class, ListOptions.builder().build(), Sort.unsorted())
            .collectList()
            .map(list -> {
                syncCache(list);
                return list.stream()
                    .filter(b -> b.getSpec() != null && b.getSpec().getVisitorId() != null)
                    .sorted(Comparator.comparing(
                        (BlockedVisitor b) -> b.getSpec().getBlockedAt(),
                        Comparator.nullsLast(Comparator.reverseOrder())
                    ))
                    .map(BlockedVisitorItem::from)
                    .toList();
            });
    }

    public Mono<BlockedVisitorItem> blockVisitor(
        String rawVisitorId,
        String reason,
        String lastIp,
        String city,
        String deviceModel,
        String os,
        String browser,
        String screen,
        String callerVisitorId
    ) {
        String vid = normalizeVisitorId(rawVisitorId);
        if (!isValidVisitorId(vid)) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入有效的访客 ID（格式如 v-a1b2c3d4e5f6）"));
        }
        String normalizedCaller = normalizeVisitorId(callerVisitorId);
        if (!normalizedCaller.isEmpty() && vid.equals(normalizedCaller)) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "不能拉黑当前管理端正在使用的设备"));
        }

        String cleanReason = (reason == null || reason.isBlank()) ? "手动拉黑" : reason.trim();
        String cleanIp = lastIp == null ? "" : BlockedIpService.normalizeIp(lastIp);
        String cleanCity = city == null ? "" : city.trim();
        String cleanDevice = deviceModel == null ? "" : deviceModel.trim();
        String cleanOs = os == null ? "" : os.trim();
        String cleanBrowser = browser == null ? "" : browser.trim();
        String cleanScreen = screen == null ? "" : screen.trim();
        String extName = toExtensionName(vid);

        return client.fetch(BlockedVisitor.class, extName)
            .flatMap(existing -> {
                BlockedVisitor.BlockedVisitorSpec spec = existing.getSpec();
                spec.setVisitorId(vid);
                spec.setReason(cleanReason);
                if (!cleanIp.isEmpty()) spec.setLastIp(cleanIp);
                if (!cleanCity.isEmpty()) spec.setCity(cleanCity);
                if (!cleanDevice.isEmpty()) spec.setDeviceModel(cleanDevice);
                if (!cleanOs.isEmpty()) spec.setOs(cleanOs);
                if (!cleanBrowser.isEmpty()) spec.setBrowser(cleanBrowser);
                if (!cleanScreen.isEmpty()) spec.setScreen(cleanScreen);
                spec.setBlockedAt(Instant.now());
                return client.update(existing);
            })
            .switchIfEmpty(Mono.defer(() -> {
                BlockedVisitor created = new BlockedVisitor();
                Metadata metadata = new Metadata();
                metadata.setName(extName);
                created.setMetadata(metadata);
                BlockedVisitor.BlockedVisitorSpec spec = created.getSpec();
                spec.setVisitorId(vid);
                spec.setReason(cleanReason);
                spec.setLastIp(cleanIp);
                spec.setCity(cleanCity);
                spec.setDeviceModel(cleanDevice);
                spec.setOs(cleanOs);
                spec.setBrowser(cleanBrowser);
                spec.setScreen(cleanScreen);
                spec.setBlockedAt(Instant.now());
                return client.create(created);
            }))
            .doOnSuccess(saved -> blockedSet.add(vid))
            .map(BlockedVisitorItem::from);
    }

    public Mono<Void> unblockVisitor(String rawVidOrName) {
        String clean = normalizeVisitorId(rawVidOrName);
        if (clean.isEmpty()) {
            return Mono.empty();
        }
        String extName = clean.startsWith("vid-") ? clean : toExtensionName(clean);
        String vid = clean.startsWith("vid-") ? clean.substring(4) : clean;
        blockedSet.remove(vid);
        return client.fetch(BlockedVisitor.class, extName)
            .flatMap(existing -> {
                if (existing.getSpec() != null && existing.getSpec().getVisitorId() != null) {
                    blockedSet.remove(normalizeVisitorId(existing.getSpec().getVisitorId()));
                }
                return client.delete(existing);
            })
            .then();
    }

    public void recordBlockedHitAsync(String visitorId, String newIp) {
        String vid = normalizeVisitorId(visitorId);
        String cleanIp = BlockedIpService.normalizeIp(newIp);
        if (vid.isEmpty() || cleanIp.isEmpty()) {
            return;
        }
        client.fetch(BlockedVisitor.class, toExtensionName(vid))
            .flatMap(existing -> {
                BlockedVisitor.BlockedVisitorSpec spec = existing.getSpec();
                if (spec == null || cleanIp.equals(spec.getLastIp())) {
                    return Mono.empty();
                }
                spec.setLastIp(cleanIp);
                return client.update(existing).then();
            })
            .onErrorResume(err -> {
                log.debug("Failed to update lastIp for blocked visitor {}: {}", vid, err.getMessage());
                return Mono.empty();
            })
            .subscribe();
    }

    private void syncCache(List<BlockedVisitor> list) {
        if (list == null) {
            return;
        }
        Set<String> fresh = new HashSet<>();
        for (BlockedVisitor b : list) {
            if (b.getSpec() != null && b.getSpec().getVisitorId() != null && !b.getSpec().getVisitorId().isBlank()) {
                fresh.add(normalizeVisitorId(b.getSpec().getVisitorId()));
            }
        }
        blockedSet.clear();
        blockedSet.addAll(fresh);
    }

    public static String normalizeVisitorId(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().toLowerCase(Locale.ROOT);
    }

    public static String toExtensionName(String vid) {
        return "vid-" + normalizeVisitorId(vid);
    }

    public static boolean isValidVisitorId(String vid) {
        String norm = normalizeVisitorId(vid);
        return !norm.isEmpty() && VID_PATTERN.matcher(norm).matches();
    }
}
