package dev.clem.visitorlogs;

import dev.clem.visitorlogs.service.BlockedIpService;
import dev.clem.visitorlogs.service.BlockedVisitorService;
import dev.clem.visitorlogs.service.DeviceParser;
import dev.clem.visitorlogs.service.VisitorRecordService;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpCookie;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import run.halo.app.security.AdditionalWebFilter;

@Component
public class VisitorLogWebFilter implements AdditionalWebFilter {

    private static final String ACCEPT_CH_VALUE =
        "Sec-CH-UA-Model, Sec-CH-UA-Platform, Sec-CH-UA-Platform-Version, Sec-CH-UA-Mobile";

    private static final byte[] FORBIDDEN_HTML = (
        "<!doctype html><html lang=\"zh-CN\"><meta charset=\"utf-8\">"
        + "<title>403 Forbidden</title>"
        + "<body style=\"font-family:sans-serif;text-align:center;padding:80px 20px;color:#333\">"
        + "<h1>403 Forbidden</h1><p>您的 IP 已被管理员禁止访问。</p></body></html>"
    ).getBytes(StandardCharsets.UTF_8);

    private static final byte[] FORBIDDEN_DEVICE_HTML = (
        "<!doctype html><html lang=\"zh-CN\"><meta charset=\"utf-8\">"
        + "<title>403 Forbidden</title>"
        + "<body style=\"font-family:sans-serif;text-align:center;padding:80px 20px;color:#333\">"
        + "<h1>403 Forbidden</h1><p>您的设备已被管理员禁止访问。</p></body></html>"
    ).getBytes(StandardCharsets.UTF_8);

    private static final List<String> EXCLUDED_PREFIXES = List.of(
        "/apis/", "/api/", "/console", "/uc", "/login", "/logout", "/signup",
        "/themes/", "/plugins/", "/upload/", "/assets/", "/actuator",
        "/favicon", "/robots.txt", "/sitemap", "/rss", "/atom", "/custom.js", "/.well-known",
        "/tougao/api/", "/visitor-logs/"
    );

    private static final List<String> EXCLUDED_EXTENSIONS = List.of(
        ".css", ".js", ".mjs", ".png", ".jpg", ".jpeg", ".gif", ".svg", ".ico",
        ".webp", ".woff", ".woff2", ".ttf", ".eot", ".map", ".xml", ".xsl",
        ".json", ".mp3", ".mp4", ".flac", ".pdf", ".zip"
    );

    private final VisitorRecordService visitorRecordService;
    private final BlockedIpService blockedIpService;
    private final BlockedVisitorService blockedVisitorService;

    public VisitorLogWebFilter(VisitorRecordService visitorRecordService,
                               BlockedIpService blockedIpService,
                               BlockedVisitorService blockedVisitorService) {
        this.visitorRecordService = visitorRecordService;
        this.blockedIpService = blockedIpService;
        this.blockedVisitorService = blockedVisitorService;
    }

    @Override
    public int getOrder() {
        return -100;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String ip = extractClientIp(request);
        HttpCookie vidCookie = request.getCookies().getFirst("vl_vid");
        String cookieVid = vidCookie != null ? vidCookie.getValue() : "";

        if (!ip.isEmpty() && !isLoopback(ip) && blockedIpService.isBlocked(ip)) {
            return writeForbidden(exchange, FORBIDDEN_HTML);
        }

        if (!ip.isEmpty() && !isLoopback(ip) && !cookieVid.isEmpty() && blockedVisitorService.isBlocked(cookieVid)) {
            return writeForbidden(exchange, FORBIDDEN_DEVICE_HTML);
        }

        if (request.getMethod() != HttpMethod.GET) {
            return chain.filter(exchange);
        }
        String path = request.getURI().getPath();
        if (path == null || shouldExcludePath(path)) {
            return chain.filter(exchange);
        }

        HttpHeaders respHeaders = exchange.getResponse().getHeaders();
        respHeaders.set("Accept-CH", ACCEPT_CH_VALUE);
        respHeaders.addAll(HttpHeaders.VARY, List.of("Sec-CH-UA-Model", "Sec-CH-UA-Platform"));

        String ua = request.getHeaders().getFirst(HttpHeaders.USER_AGENT);
        DeviceParser.ClientHints hints = extractClientHints(request.getHeaders());

        return chain.filter(exchange).doOnSuccess(ignored -> {
            if (ip.isBlank() || isLoopback(ip)) {
                return;
            }
            HttpStatusCode status = exchange.getResponse().getStatusCode();
            if (status == null || status.is2xxSuccessful() || status.value() == 304) {
                visitorRecordService.recordVisitAsync(ip, path, ua, hints, cookieVid);
            }
        });
    }

    private static Mono<Void> writeForbidden(ServerWebExchange exchange, byte[] htmlBytes) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.FORBIDDEN);
        response.getHeaders().setContentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8));
        response.getHeaders().setCacheControl("no-store");
        DataBuffer buffer = response.bufferFactory().wrap(htmlBytes);
        return response.writeWith(Mono.just(buffer));
    }

    private static DeviceParser.ClientHints extractClientHints(HttpHeaders headers) {
        String model = unquote(headers.getFirst("Sec-CH-UA-Model"));
        String platform = unquote(headers.getFirst("Sec-CH-UA-Platform"));
        String platformVersion = unquote(headers.getFirst("Sec-CH-UA-Platform-Version"));
        if (model.isEmpty() && platform.isEmpty() && platformVersion.isEmpty()) {
            return null;
        }
        return new DeviceParser.ClientHints(model, platform, platformVersion);
    }

    private static String unquote(String value) {
        if (value == null) return "";
        String v = value.trim();
        if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) {
            v = v.substring(1, v.length() - 1).trim();
        }
        return v;
    }

    private static boolean shouldExcludePath(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        for (String prefix : EXCLUDED_PREFIXES) {
            if (lower.startsWith(prefix)) {
                return true;
            }
        }
        for (String ext : EXCLUDED_EXTENSIONS) {
            if (lower.endsWith(ext)) {
                return true;
            }
        }
        return false;
    }

    private static String extractClientIp(ServerHttpRequest request) {
        String realIp = request.getHeaders().getFirst("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return BlockedIpService.normalizeIp(realIp);
        }
        String xff = request.getHeaders().getFirst("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            String first = xff.split(",")[0].trim();
            if (!first.isEmpty()) {
                return BlockedIpService.normalizeIp(first);
            }
        }
        InetSocketAddress remote = request.getRemoteAddress();
        if (remote != null && remote.getAddress() != null) {
            return BlockedIpService.normalizeIp(remote.getAddress().getHostAddress());
        }
        return "";
    }

    private static boolean isLoopback(String ip) {
        return "127.0.0.1".equals(ip) || "::1".equals(ip) || "0:0:0:0:0:0:0:1".equals(ip);
    }
}
