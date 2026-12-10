package dev.clem.visitorlogs.service;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class DeviceParser {

    public record ParsedDevice(String deviceModel, String os, String browser, boolean bot) {
    }

    public record ClientHints(String model, String platform, String platformVersion) {
        public boolean hasUsefulHints() {
            return (model != null && !model.isBlank() && !"K".equalsIgnoreCase(model.trim()))
                || (platformVersion != null && !platformVersion.isBlank());
        }
    }

    private static final Pattern IPHONE_OS = Pattern.compile("iPhone OS (\\d+[._]\\d+(?:[._]\\d+)?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern IPAD_OS = Pattern.compile("CPU OS (\\d+[._]\\d+(?:[._]\\d+)?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern ANDROID_VER = Pattern.compile("Android\\s+(\\d+(?:\\.\\d+)?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern ANDROID_MODEL = Pattern.compile("Android\\s+[^;)]+;\\s*([^;)]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern MAC_OS = Pattern.compile("Mac OS X (\\d+[._]\\d+(?:[._]\\d+)?)", Pattern.CASE_INSENSITIVE);

    private static final Pattern EDGE = Pattern.compile("Edg[eA]?/(\\d+)");
    private static final Pattern OPR = Pattern.compile("OPR/(\\d+)");
    private static final Pattern FIREFOX = Pattern.compile("Firefox/(\\d+)");
    private static final Pattern CHROME = Pattern.compile("Chrome/(\\d+)");
    private static final Pattern SAFARI_VER = Pattern.compile("Version/([\\d.]+).*Safari");

    private static final Pattern VIVO_CODE = Pattern.compile("^(?:V\\d{4}[A-Z0-9]*|PD\\d{4}[A-Z0-9]*)$");
    private static final Pattern XIAOMI_CODE = Pattern.compile("^(?:\\d{5}[A-Z0-9]{4,7}|M2\\d{3}[A-Z0-9]+)$");
    private static final Pattern OPPO_CODE = Pattern.compile("^(?:CPH\\d+|P[A-Z]{2,3}\\d{2,3}[A-Z]?)$");
    private static final Pattern ONEPLUS_CODE = Pattern.compile("^(?:LE\\d{4}|NE\\d{4}|KB\\d{4}|IN\\d{4}|GM\\d{4}|HD\\d{4})$");
    private static final Pattern HUAWEI_PREFIX = Pattern.compile("^(?:ELS|ANA|NOH|ABR|ALN|BRA|CET|DCO|FNE|JAD|LNA|MNA|NAM|OCE|VOG|ELE|TAS|LIO|MATE|HMA|LYA|EVA|CLT|EML)-");
    private static final Pattern HONOR_PREFIX = Pattern.compile("^(?:REA|PGT|BVL|ELI|FCP|MGA|NTH|RNA|VER|ALI|LGE|YOK|SDY)-");

    private DeviceParser() {
    }

    public static ParsedDevice parse(String userAgent) {
        return parse(userAgent, null);
    }

    public static ParsedDevice parse(String userAgent, ClientHints hints) {
        ParsedDevice base = parseBase(userAgent);
        if (hints == null || base.bot()) {
            return base;
        }
        String deviceModel = base.deviceModel();
        String os = base.os();

        String hintModel = hints.model() == null ? "" : hints.model().trim();
        String hintPlatform = hints.platform() == null ? "" : hints.platform().trim();
        String hintVersion = hints.platformVersion() == null ? "" : hints.platformVersion().trim();

        if (!hintModel.isEmpty() && !"K".equalsIgnoreCase(hintModel)) {
            if ("HarmonyOS".equalsIgnoreCase(hintPlatform) || "OpenHarmony".equalsIgnoreCase(hintPlatform)
                || os.contains("HarmonyOS")) {
                deviceModel = hintModel.toUpperCase(Locale.ROOT).startsWith("HUAWEI")
                    ? hintModel
                    : "华为 " + hintModel;
            } else {
                deviceModel = classifyAndroidModel(hintModel);
            }
        }

        if (!hintVersion.isEmpty()) {
            String platLower = hintPlatform.isEmpty()
                ? os.toLowerCase(Locale.ROOT)
                : hintPlatform.toLowerCase(Locale.ROOT);
            if (platLower.contains("windows")) {
                int major = parseMajorVersion(hintVersion);
                if (major >= 13) {
                    os = "Windows 11";
                    deviceModel = "Windows 11 PC";
                } else if (major >= 1) {
                    os = "Windows 10";
                    deviceModel = "Windows 10 PC";
                }
            } else if (platLower.contains("android")) {
                String cleanVer = formatAndroidHintVersion(hintVersion);
                if (!cleanVer.isEmpty()) {
                    os = "Android " + cleanVer;
                }
            } else if (platLower.contains("mac")) {
                String cleanVer = formatMacHintVersion(hintVersion);
                if (!cleanVer.isEmpty()) {
                    os = "macOS " + cleanVer;
                }
            }
        }

        return new ParsedDevice(deviceModel, os, base.browser(), false);
    }

    private static ParsedDevice parseBase(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return new ParsedDevice("未知设备", "未知", "未知", false);
        }
        String ua = userAgent.trim();
        String lower = ua.toLowerCase(Locale.ROOT);

        String browser = parseBrowser(ua, lower);
        String os = parseOs(ua, lower);

        String botName = detectBotName(lower);
        if (botName != null) {
            return new ParsedDevice(botName, os, browser, true);
        }

        if (lower.contains("iphone")) {
            Matcher m = IPHONE_OS.matcher(ua);
            String ios = m.find() ? "iOS " + m.group(1).replace('_', '.') : "iOS";
            return new ParsedDevice("iPhone (" + ios + ")", ios, browser, false);
        }
        if (lower.contains("ipad")) {
            Matcher m = IPAD_OS.matcher(ua);
            String ipados = m.find() ? "iPadOS " + m.group(1).replace('_', '.') : "iPadOS";
            return new ParsedDevice("iPad (" + ipados + ")", ipados, browser, false);
        }

        if (lower.contains("harmonyos") || lower.contains("openharmony")) {
            String model = extractAndroidModel(ua);
            if (!model.isEmpty() && !model.equalsIgnoreCase("K") && !model.equalsIgnoreCase("Phone")) {
                return new ParsedDevice("华为 " + model, "HarmonyOS", browser, false);
            }
            return new ParsedDevice("华为 HarmonyOS", "HarmonyOS", browser, false);
        }

        if (lower.contains("android")) {
            String rawModel = extractAndroidModel(ua);
            String device = classifyAndroidModel(rawModel);
            return new ParsedDevice(device, os, browser, false);
        }

        if (lower.contains("windows")) {
            return new ParsedDevice("Windows PC", os, browser, false);
        }
        if (lower.contains("macintosh") || lower.contains("mac os x")) {
            return new ParsedDevice("Mac", os, browser, false);
        }
        if (lower.contains("cros")) {
            return new ParsedDevice("Chromebook", "ChromeOS", browser, false);
        }
        if (lower.contains("linux") || lower.contains("ubuntu")) {
            return new ParsedDevice("Linux PC", os, browser, false);
        }

        return new ParsedDevice("其他设备", os, browser, false);
    }

    private static int parseMajorVersion(String version) {
        String[] parts = version.split("\\.");
        if (parts.length == 0) return -1;
        try {
            return Integer.parseInt(parts[0].replaceAll("[^0-9]", ""));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String formatAndroidHintVersion(String version) {
        String[] parts = version.split("\\.");
        if (parts.length == 0) return "";
        if (parts.length == 1 || "0".equals(parts[1])) {
            return parts[0];
        }
        return parts[0] + "." + parts[1];
    }

    private static String formatMacHintVersion(String version) {
        String[] parts = version.split("\\.");
        if (parts.length >= 2) {
            return "0".equals(parts[1]) ? parts[0] : parts[0] + "." + parts[1];
        }
        return version;
    }

    private static String detectBotName(String lower) {
        if (lower.contains("bingbot")) return "Bingbot (爬虫)";
        if (lower.contains("baiduspider")) return "百度蜘蛛 (爬虫)";
        if (lower.contains("googlebot")) return "Googlebot (爬虫)";
        if (lower.contains("bytespider")) return "Bytespider (爬虫)";
        if (lower.contains("petalbot")) return "PetalBot (爬虫)";
        if (lower.contains("yandexbot")) return "YandexBot (爬虫)";
        if (lower.contains("sogou")) return "搜狗蜘蛛 (爬虫)";
        if (lower.contains("360spider")) return "360蜘蛛 (爬虫)";
        if (lower.contains("ahrefsbot")) return "AhrefsBot (爬虫)";
        if (lower.contains("semrushbot")) return "SemrushBot (爬虫)";
        if (lower.contains("gptbot") || lower.contains("oai-searchbot")) return "GPTBot (爬虫)";
        if (lower.contains("claudebot") || lower.contains("anthropic")) return "ClaudeBot (爬虫)";
        if (lower.contains("applebot")) return "Applebot (爬虫)";
        if (lower.contains("dotbot")) return "DotBot (爬虫)";
        if (lower.contains("mj12bot")) return "MJ12bot (爬虫)";
        if (lower.contains("telegrambot")) return "TelegramBot";
        if (lower.contains("twitterbot")) return "Twitterbot";
        if (lower.contains("facebookexternalhit")) return "FacebookBot";
        if (lower.contains("headlesschrome")) return "Headless Chrome (脚本)";
        if (lower.contains("curl/") || lower.startsWith("curl")) return "curl (脚本)";
        if (lower.contains("wget/")) return "wget (脚本)";
        if (lower.contains("python-requests") || lower.contains("python-urllib") || lower.contains("httpx")) return "Python (脚本)";
        if (lower.contains("go-http-client")) return "Go-http-client (脚本)";
        if (lower.contains("bot") || lower.contains("spider") || lower.contains("crawler") || lower.contains("scraper")) {
            return "网络爬虫";
        }
        return null;
    }

    private static String extractAndroidModel(String ua) {
        Matcher m = ANDROID_MODEL.matcher(ua);
        if (!m.find()) {
            return "";
        }
        String candidate = m.group(1).trim();
        int buildIdx = candidate.indexOf(" Build/");
        if (buildIdx >= 0) {
            candidate = candidate.substring(0, buildIdx).trim();
        }
        if (candidate.endsWith("; wv") || candidate.equals("wv")) {
            candidate = candidate.replace("; wv", "").trim();
        }
        if (candidate.equalsIgnoreCase("U") || candidate.equalsIgnoreCase("wv")
            || candidate.matches("^[a-z]{2}[-_][A-Za-z]{2}$")) {
            return "";
        }
        return candidate;
    }

    public static String classifyAndroidModel(String model) {
        if (model == null || model.isBlank() || model.equalsIgnoreCase("K")) {
            return "Android 手机";
        }
        String upper = model.toUpperCase(Locale.ROOT);
        if (VIVO_CODE.matcher(upper).matches() || upper.startsWith("VIVO")) {
            return upper.startsWith("VIVO") ? model : "vivo " + model;
        }
        if (XIAOMI_CODE.matcher(upper).matches() || upper.startsWith("REDMI")
            || upper.startsWith("MI ") || upper.startsWith("XIAOMI") || upper.startsWith("POCO")) {
            if (upper.startsWith("XIAOMI") || upper.startsWith("REDMI") || upper.startsWith("POCO") || upper.startsWith("MI ")) {
                return model;
            }
            return "小米/Redmi " + model;
        }
        if (OPPO_CODE.matcher(upper).matches() || upper.startsWith("OPPO")) {
            return upper.startsWith("OPPO") ? model : "OPPO " + model;
        }
        if (ONEPLUS_CODE.matcher(upper).matches() || upper.startsWith("ONEPLUS")) {
            return upper.startsWith("ONEPLUS") ? model : "一加 " + model;
        }
        if (upper.startsWith("SM-")) {
            return "三星 " + model;
        }
        if (upper.startsWith("PIXEL")) {
            return "Google " + model;
        }
        if (upper.startsWith("HUAWEI") || HUAWEI_PREFIX.matcher(upper).find()) {
            return upper.startsWith("HUAWEI") ? model : "华为 " + model;
        }
        if (upper.startsWith("HONOR") || HONOR_PREFIX.matcher(upper).find()) {
            return upper.startsWith("HONOR") ? model : "荣耀 " + model;
        }
        if (upper.startsWith("RMX")) {
            return "realme " + model;
        }
        if (upper.startsWith("ASUS")) {
            return "华硕 " + model.replace('_', ' ');
        }
        return model;
    }

    private static String parseOs(String ua, String lower) {
        if (lower.contains("iphone")) {
            Matcher m = IPHONE_OS.matcher(ua);
            return m.find() ? "iOS " + m.group(1).replace('_', '.') : "iOS";
        }
        if (lower.contains("ipad")) {
            Matcher m = IPAD_OS.matcher(ua);
            return m.find() ? "iPadOS " + m.group(1).replace('_', '.') : "iPadOS";
        }
        if (lower.contains("harmonyos") || lower.contains("openharmony")) {
            return "HarmonyOS";
        }
        if (lower.contains("android")) {
            Matcher m = ANDROID_VER.matcher(ua);
            return m.find() ? "Android " + m.group(1) : "Android";
        }
        if (lower.contains("windows nt 10.0")) return "Windows 10/11";
        if (lower.contains("windows nt 6.3")) return "Windows 8.1";
        if (lower.contains("windows nt 6.2")) return "Windows 8";
        if (lower.contains("windows nt 6.1")) return "Windows 7";
        if (lower.contains("windows")) return "Windows";
        if (lower.contains("mac os x")) {
            Matcher m = MAC_OS.matcher(ua);
            return m.find() ? "macOS " + m.group(1).replace('_', '.') : "macOS";
        }
        if (lower.contains("cros")) return "ChromeOS";
        if (lower.contains("ubuntu")) return "Ubuntu";
        if (lower.contains("linux")) return "Linux";
        return "未知";
    }

    private static String parseBrowser(String ua, String lower) {
        if (lower.contains("micromessenger")) return "微信";
        if (lower.contains("qq/")) return "QQ";
        if (lower.contains("antigravity/")) return "Antigravity";
        Matcher m;
        if ((m = EDGE.matcher(ua)).find()) return "Edge " + m.group(1);
        if ((m = OPR.matcher(ua)).find()) return "Opera " + m.group(1);
        if ((m = FIREFOX.matcher(ua)).find()) return "Firefox " + m.group(1);
        if ((m = CHROME.matcher(ua)).find()) {
            return lower.contains("; wv)") ? "WebView (Chrome " + m.group(1) + ")" : "Chrome " + m.group(1);
        }
        if ((m = SAFARI_VER.matcher(ua)).find()) return "Safari " + m.group(1);
        return "其他";
    }
}
