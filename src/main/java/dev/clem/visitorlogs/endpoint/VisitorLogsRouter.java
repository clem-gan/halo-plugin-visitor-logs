package dev.clem.visitorlogs.endpoint;

import dev.clem.visitorlogs.service.BlockedIpService;
import dev.clem.visitorlogs.service.BlockedVisitorService;
import dev.clem.visitorlogs.service.DashboardVisibilityService;
import dev.clem.visitorlogs.service.DeviceParser;
import dev.clem.visitorlogs.service.VisitorRecordService;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpCookie;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

@Component
public class VisitorLogsRouter {

    public static final String BASE = "/apis/console.api.visitorlogs.clem.dev/v1alpha1";

    public record BlockIpRequest(String ip, String reason, String city, String deviceModel) {
    }

    public record BlockVisitorRequest(
        String visitorId,
        String reason,
        String lastIp,
        String city,
        String deviceModel,
        String os,
        String browser,
        String screen
    ) {
    }

    public record VisibilityRequest(boolean enabled) {
    }

    private final VisitorRecordService recordService;
    private final BlockedIpService blockedIpService;
    private final BlockedVisitorService blockedVisitorService;
    private final DashboardVisibilityService dashboardVisibilityService;
    private final String beaconJs;

    public VisitorLogsRouter(VisitorRecordService recordService, BlockedIpService blockedIpService,
                             BlockedVisitorService blockedVisitorService,
                             DashboardVisibilityService dashboardVisibilityService) {
        this.recordService = recordService;
        this.blockedIpService = blockedIpService;
        this.blockedVisitorService = blockedVisitorService;
        this.dashboardVisibilityService = dashboardVisibilityService;
        this.beaconJs = loadBeaconJs();
    }

    @Bean
    public RouterFunction<ServerResponse> visitorLogsRoutes() {
        return RouterFunctions.route()
            .GET(BASE + "/records", this::records)
            .GET(BASE + "/stats", this::stats)
            .DELETE(BASE + "/records/{name}", this::deleteOne)
            .DELETE(BASE + "/records", this::clearAll)
            .GET(BASE + "/blocked-ips", this::listBlocked)
            .POST(BASE + "/blocked-ips", this::blockIp)
            .DELETE(BASE + "/blocked-ips/{ip}", this::unblockIp)
            .GET(BASE + "/blocked-visitors", this::listBlockedVisitors)
            .POST(BASE + "/blocked-visitors", this::blockVisitor)
            .DELETE(BASE + "/blocked-visitors/{visitorId}", this::unblockVisitor)
            .GET(BASE + "/dashboard-visibility", this::getDashboardVisibility)
            .PUT(BASE + "/dashboard-visibility", this::setDashboardVisibility)
            .GET("/visitor-logs/beacon.js", this::serveBeaconJs)
            .GET("/visitor-logs/beacon", this::receiveBeacon)
            .build();
    }

    private Mono<ServerResponse> records(ServerRequest request) {
        int page = intParam(request, "page", 1);
        int size = intParam(request, "size", 20);
        String keyword = request.queryParam("keyword").orElse("");
        boolean hideBots = boolParam(request, "hideBots", false);
        int days = intParam(request, "days", 0);
        return recordService.queryPage(page, size, keyword, hideBots, days)
            .flatMap(res -> ServerResponse.ok().bodyValue(res));
    }

    private Mono<ServerResponse> stats(ServerRequest request) {
        boolean hideBots = boolParam(request, "hideBots", false);
        return recordService.computeStats(hideBots)
            .flatMap(res -> ServerResponse.ok().bodyValue(res));
    }

    private Mono<ServerResponse> deleteOne(ServerRequest request) {
        String name = request.pathVariable("name");
        return recordService.deleteRecord(name)
            .then(ServerResponse.ok().bodyValue(Map.of("deleted", name)));
    }

    private Mono<ServerResponse> clearAll(ServerRequest request) {
        return recordService.clearAll()
            .flatMap(count -> ServerResponse.ok().bodyValue(Map.of("deletedCount", count)));
    }

    private Mono<ServerResponse> listBlocked(ServerRequest request) {
        return blockedIpService.listBlocked()
            .flatMap(list -> ServerResponse.ok().bodyValue(list));
    }

    private Mono<ServerResponse> blockIp(ServerRequest request) {
        String callerIp = extractCallerIp(request);
        return request.bodyToMono(BlockIpRequest.class)
            .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "请求体不能为空")))
            .flatMap(req -> blockedIpService.blockIp(req.ip(), req.reason(), req.city(), req.deviceModel(), callerIp))
            .flatMap(saved -> ServerResponse.ok().bodyValue(saved));
    }

    private Mono<ServerResponse> unblockIp(ServerRequest request) {
        String ip = request.pathVariable("ip");
        return blockedIpService.unblockIp(ip)
            .then(ServerResponse.ok().bodyValue(Map.of("unblocked", ip)));
    }

    private Mono<ServerResponse> listBlockedVisitors(ServerRequest request) {
        return blockedVisitorService.listBlocked()
            .flatMap(list -> ServerResponse.ok().bodyValue(list));
    }

    private Mono<ServerResponse> blockVisitor(ServerRequest request) {
        String callerVid = extractCallerVisitorId(request);
        return request.bodyToMono(BlockVisitorRequest.class)
            .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "请求体不能为空")))
            .flatMap(req -> blockedVisitorService.blockVisitor(
                req.visitorId(),
                req.reason(),
                req.lastIp(),
                req.city(),
                req.deviceModel(),
                req.os(),
                req.browser(),
                req.screen(),
                callerVid
            ))
            .flatMap(saved -> ServerResponse.ok().bodyValue(saved));
    }

    private Mono<ServerResponse> unblockVisitor(ServerRequest request) {
        String visitorId = request.pathVariable("visitorId");
        return blockedVisitorService.unblockVisitor(visitorId)
            .then(ServerResponse.ok().bodyValue(Map.of("unblocked", visitorId)));
    }

    private Mono<ServerResponse> getDashboardVisibility(ServerRequest request) {
        return request.principal()
            .map(Principal::getName)
            .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "未登录")))
            .flatMap(dashboardVisibilityService::getVisibility)
            .flatMap(res -> ServerResponse.ok().bodyValue(res));
    }

    private Mono<ServerResponse> setDashboardVisibility(ServerRequest request) {
        return request.principal()
            .map(Principal::getName)
            .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "未登录")))
            .flatMap(username -> request.bodyToMono(VisibilityRequest.class)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "请求体不能为空")))
                .flatMap(req -> dashboardVisibilityService.setVisibility(username, req.enabled())))
            .flatMap(res -> ServerResponse.ok().bodyValue(res));
    }

    private Mono<ServerResponse> serveBeaconJs(ServerRequest request) {
        return ServerResponse.ok()
            .header(HttpHeaders.CONTENT_TYPE, "application/javascript; charset=utf-8")
            .cacheControl(CacheControl.maxAge(java.time.Duration.ofDays(1)).cachePublic())
            .bodyValue(beaconJs);
    }

    private Mono<ServerResponse> receiveBeacon(ServerRequest request) {
        String ip = extractCallerIp(request);
        if (ip.isEmpty() || "127.0.0.1".equals(ip) || "::1".equals(ip) || "0:0:0:0:0:0:0:1".equals(ip)) {
            return noContent();
        }
        String vid = request.queryParam("vid").orElse("");
        if (blockedVisitorService.isBlocked(vid)) {
            String normalizedVid = BlockedVisitorService.normalizeVisitorId(vid);
            blockedVisitorService.recordBlockedHitAsync(normalizedVid, ip);
            return blockedIpService.blockIp(ip, "关联拉黑设备 " + normalizedVid, null, null, "")
                .onErrorResume(err -> Mono.empty())
                .then(forbiddenBeacon());
        }
        String path = request.queryParam("path").orElse("/");
        String model = request.queryParam("m").orElse("");
        String platform = request.queryParam("p").orElse("");
        String platformVersion = request.queryParam("pv").orElse("");
        String screen = request.queryParam("sc").orElse("");
        String ua = request.headers().firstHeader(HttpHeaders.USER_AGENT);
        DeviceParser.ClientHints hints = new DeviceParser.ClientHints(model, platform, platformVersion);

        return recordService.enrichRecentVisit(ip, path, ua, vid, hints, screen)
            .then(noContent());
    }

    private static Mono<ServerResponse> forbiddenBeacon() {
        return ServerResponse.status(HttpStatus.FORBIDDEN)
            .cacheControl(CacheControl.noStore())
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(Map.of("blocked", true, "reason", "您的设备已被管理员禁止访问。"));
    }

    private static String extractCallerVisitorId(ServerRequest request) {
        HttpCookie cookie = request.cookies().getFirst("vl_vid");
        return cookie != null ? cookie.getValue() : "";
    }

    private static Mono<ServerResponse> noContent() {
        return ServerResponse.noContent()
            .cacheControl(CacheControl.noStore())
            .build();
    }

    private static String loadBeaconJs() {
        try (InputStream in = VisitorLogsRouter.class.getClassLoader().getResourceAsStream("static/visitor-beacon.js")) {
            if (in != null) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private static String extractCallerIp(ServerRequest request) {
        String realIp = request.headers().firstHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return BlockedIpService.normalizeIp(realIp);
        }
        String xff = request.headers().firstHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            String first = xff.split(",")[0].trim();
            if (!first.isEmpty()) {
                return BlockedIpService.normalizeIp(first);
            }
        }
        return request.remoteAddress()
            .map(InetSocketAddress::getAddress)
            .map(addr -> BlockedIpService.normalizeIp(addr.getHostAddress()))
            .orElse("");
    }

    private static int intParam(ServerRequest req, String name, int def) {
        return req.queryParam(name).map(v -> {
            try {
                return Integer.parseInt(v);
            } catch (NumberFormatException e) {
                return def;
            }
        }).orElse(def);
    }

    private static boolean boolParam(ServerRequest req, String name, boolean def) {
        return req.queryParam(name).map(Boolean::parseBoolean).orElse(def);
    }
}
