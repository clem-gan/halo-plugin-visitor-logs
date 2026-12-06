package dev.clem.visitorlogs.endpoint;

import dev.clem.visitorlogs.service.BlockedIpService;
import dev.clem.visitorlogs.service.VisitorRecordService;
import java.net.InetSocketAddress;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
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

    private final VisitorRecordService recordService;
    private final BlockedIpService blockedIpService;

    public VisitorLogsRouter(VisitorRecordService recordService, BlockedIpService blockedIpService) {
        this.recordService = recordService;
        this.blockedIpService = blockedIpService;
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
