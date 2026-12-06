#!/usr/bin/env python3
"""Import historical Nginx access logs into Halo visitor-logs PostgreSQL extensions."""

import argparse
import collections
import datetime
import gzip
import hashlib
import ipaddress
import json
import os
import re
import subprocess
import time
import urllib.request

LOG_RE = re.compile(
    r'^(\S+) \S+ \S+ \[([^\]]+)\] "(\S+) ([^"]+) HTTP/[^"]+" (\d+) \d+ "([^"]*)" "([^"]*)"'
)

EXCLUDED_PREFIXES = (
    "/apis/", "/api/", "/console", "/uc", "/login", "/logout", "/signup",
    "/themes/", "/plugins/", "/upload/", "/assets/", "/actuator",
    "/favicon", "/robots.txt", "/sitemap", "/rss", "/atom", "/.well-known",
)
EXCLUDED_EXTS = (
    ".css", ".js", ".mjs", ".png", ".jpg", ".jpeg", ".gif", ".svg", ".ico",
    ".webp", ".woff", ".woff2", ".ttf", ".eot", ".map", ".xml", ".xsl",
    ".json", ".mp3", ".mp4", ".flac", ".pdf", ".zip",
)

IPHONE_OS = re.compile(r"iPhone OS (\d+[._]\d+(?:[._]\d+)?)", re.I)
IPAD_OS = re.compile(r"CPU OS (\d+[._]\d+(?:[._]\d+)?)", re.I)
ANDROID_VER = re.compile(r"Android\s+(\d+(?:\.\d+)?)", re.I)
ANDROID_MODEL = re.compile(r"Android\s+[^;)]+;\s*([^;)]+)", re.I)
MAC_OS = re.compile(r"Mac OS X (\d+[._]\d+(?:[._]\d+)?)", re.I)
EDGE = re.compile(r"Edg[eA]?/(\d+)")
OPR = re.compile(r"OPR/(\d+)")
FIREFOX = re.compile(r"Firefox/(\d+)")
CHROME = re.compile(r"Chrome/(\d+)")
SAFARI_VER = re.compile(r"Version/([\d.]+).*Safari")

VIVO_CODE = re.compile(r"^(?:V\d{4}[A-Z0-9]*|PD\d{4}[A-Z0-9]*)$")
XIAOMI_CODE = re.compile(r"^(?:\d{5}[A-Z0-9]{4,7}|M2\d{3}[A-Z0-9]+)$")
OPPO_CODE = re.compile(r"^(?:CPH\d+|P[A-Z]{2,3}\d{2,3}[A-Z]?)$")
ONEPLUS_CODE = re.compile(r"^(?:LE\d{4}|NE\d{4}|KB\d{4}|IN\d{4}|GM\d{4}|HD\d{4})$")
HUAWEI_PREFIX = re.compile(r"^(?:ELS|ANA|NOH|ABR|ALN|BRA|CET|DCO|FNE|JAD|LNA|MNA|NAM|OCE|VOG|ELE|TAS|LIO|MATE|HMA|LYA|EVA|CLT|EML)-")
HONOR_PREFIX = re.compile(r"^(?:REA|PGT|BVL|ELI|FCP|MGA|NTH|RNA|VER|ALI|LGE|YOK|SDY)-")


def detect_bot(lower: str):
    checks = [
        ("bingbot", "Bingbot (爬虫)"),
        ("baiduspider", "百度蜘蛛 (爬虫)"),
        ("googlebot", "Googlebot (爬虫)"),
        ("bytespider", "Bytespider (爬虫)"),
        ("petalbot", "PetalBot (爬虫)"),
        ("yandexbot", "YandexBot (爬虫)"),
        ("sogou", "搜狗蜘蛛 (爬虫)"),
        ("360spider", "360蜘蛛 (爬虫)"),
        ("ahrefsbot", "AhrefsBot (爬虫)"),
        ("semrushbot", "SemrushBot (爬虫)"),
        ("gptbot", "GPTBot (爬虫)"),
        ("oai-searchbot", "GPTBot (爬虫)"),
        ("claudebot", "ClaudeBot (爬虫)"),
        ("anthropic", "ClaudeBot (爬虫)"),
        ("applebot", "Applebot (爬虫)"),
        ("dotbot", "DotBot (爬虫)"),
        ("mj12bot", "MJ12bot (爬虫)"),
        ("telegrambot", "TelegramBot"),
        ("twitterbot", "Twitterbot"),
        ("facebookexternalhit", "FacebookBot"),
        ("headlesschrome", "Headless Chrome (脚本)"),
        ("curl/", "curl (脚本)"),
        ("wget/", "wget (脚本)"),
        ("python-requests", "Python (脚本)"),
        ("python-urllib", "Python (脚本)"),
        ("httpx", "Python (脚本)"),
        ("go-http-client", "Go-http-client (脚本)"),
    ]
    for needle, label in checks:
        if needle in lower:
            return label
    if lower.startswith("curl"):
        return "curl (脚本)"
    if any(k in lower for k in ("bot", "spider", "crawler", "scraper")):
        return "网络爬虫"
    return None


def parse_browser(ua: str, lower: str) -> str:
    if "micromessenger" in lower:
        return "微信"
    if "qq/" in lower:
        return "QQ"
    for pat, prefix in ((EDGE, "Edge "), (OPR, "Opera "), (FIREFOX, "Firefox ")):
        m = pat.search(ua)
        if m:
            return prefix + m.group(1)
    m = CHROME.search(ua)
    if m:
        return f"WebView (Chrome {m.group(1)})" if "; wv)" in lower else f"Chrome {m.group(1)}"
    m = SAFARI_VER.search(ua)
    if m:
        return f"Safari {m.group(1)}"
    return "其他"


def parse_os(ua: str, lower: str) -> str:
    if "iphone" in lower:
        m = IPHONE_OS.search(ua)
        return "iOS " + m.group(1).replace("_", ".") if m else "iOS"
    if "ipad" in lower:
        m = IPAD_OS.search(ua)
        return "iPadOS " + m.group(1).replace("_", ".") if m else "iPadOS"
    if "harmonyos" in lower or "openharmony" in lower:
        return "HarmonyOS"
    if "android" in lower:
        m = ANDROID_VER.search(ua)
        return "Android " + m.group(1) if m else "Android"
    if "windows nt 10.0" in lower:
        return "Windows 10/11"
    if "windows nt 6.3" in lower:
        return "Windows 8.1"
    if "windows nt 6.2" in lower:
        return "Windows 8"
    if "windows nt 6.1" in lower:
        return "Windows 7"
    if "windows" in lower:
        return "Windows"
    if "mac os x" in lower:
        m = MAC_OS.search(ua)
        return "macOS " + m.group(1).replace("_", ".") if m else "macOS"
    if "cros" in lower:
        return "ChromeOS"
    if "ubuntu" in lower:
        return "Ubuntu"
    if "linux" in lower:
        return "Linux"
    return "未知"


def extract_android_model(ua: str) -> str:
    m = ANDROID_MODEL.search(ua)
    if not m:
        return ""
    cand = m.group(1).strip()
    if " Build/" in cand:
        cand = cand.split(" Build/", 1)[0].strip()
    cand = cand.replace("; wv", "").strip()
    if cand.lower() in ("u", "wv") or re.match(r"^[a-z]{2}[-_][A-Za-z]{2}$", cand):
        return ""
    return cand


def classify_android_model(model: str) -> str:
    if not model or model.upper() == "K":
        return "Android 手机"
    up = model.upper()
    if VIVO_CODE.match(up) or up.startswith("VIVO"):
        return model if up.startswith("VIVO") else f"vivo {model}"
    if XIAOMI_CODE.match(up) or up.startswith(("REDMI", "MI ", "XIAOMI", "POCO")):
        return model if up.startswith(("XIAOMI", "REDMI", "POCO", "MI ")) else f"小米/Redmi {model}"
    if OPPO_CODE.match(up) or up.startswith("OPPO"):
        return model if up.startswith("OPPO") else f"OPPO {model}"
    if ONEPLUS_CODE.match(up) or up.startswith("ONEPLUS"):
        return model if up.startswith("ONEPLUS") else f"一加 {model}"
    if up.startswith("SM-"):
        return f"三星 {model}"
    if up.startswith("PIXEL"):
        return f"Google {model}"
    if up.startswith("HUAWEI") or HUAWEI_PREFIX.match(up):
        return model if up.startswith("HUAWEI") else f"华为 {model}"
    if up.startswith("HONOR") or HONOR_PREFIX.match(up):
        return model if up.startswith("HONOR") else f"荣耀 {model}"
    if up.startswith("RMX"):
        return f"realme {model}"
    if up.startswith("ASUS"):
        return "华硕 " + model.replace("_", " ")
    return model


def parse_device(ua: str):
    if not ua or not ua.strip():
        return "未知设备", "未知", "未知", False
    ua = ua.strip()
    lower = ua.lower()
    browser = parse_browser(ua, lower)
    os_name = parse_os(ua, lower)
    bot_name = detect_bot(lower)
    if bot_name:
        return bot_name, os_name, browser, True
    if "iphone" in lower:
        m = IPHONE_OS.search(ua)
        ios = "iOS " + m.group(1).replace("_", ".") if m else "iOS"
        return f"iPhone ({ios})", ios, browser, False
    if "ipad" in lower:
        m = IPAD_OS.search(ua)
        ipados = "iPadOS " + m.group(1).replace("_", ".") if m else "iPadOS"
        return f"iPad ({ipados})", ipados, browser, False
    if "harmonyos" in lower or "openharmony" in lower:
        model = extract_android_model(ua)
        if model and model.lower() not in ("k", "phone"):
            return f"华为 {model}", "HarmonyOS", browser, False
        return "华为 HarmonyOS", "HarmonyOS", browser, False
    if "android" in lower:
        return classify_android_model(extract_android_model(ua)), os_name, browser, False
    if "windows" in lower:
        return "Windows PC", os_name, browser, False
    if "macintosh" in lower or "mac os x" in lower:
        return "Mac", os_name, browser, False
    if "cros" in lower:
        return "Chromebook", "ChromeOS", browser, False
    if "linux" in lower or "ubuntu" in lower:
        return "Linux PC", os_name, browser, False
    return "其他设备", os_name, browser, False


def format_display_city(country: str, region: str, raw_city: str) -> str:
    c = (country or "").strip()
    r = (region or "").strip()
    ct = (raw_city or "").strip()
    if c == "中国":
        if r and ct:
            if re.sub(r"[省市]$", "", r) == re.sub(r"[省市]$", "", ct):
                return ct
            return f"{r} · {ct}"
        return ct or r or "中国"
    if c in ("香港", "澳门", "台湾"):
        return f"{c} · {ct}" if ct and ct != c else c
    if c:
        if ct:
            return f"{c} · {ct}"
        if r:
            return f"{c} · {r}"
        return c
    return ct or r or "未知"


def is_private(ip: str) -> bool:
    try:
        addr = ipaddress.ip_address(ip)
        return addr.is_loopback or addr.is_private or addr.is_link_local
    except ValueError:
        return False


def should_exclude_path(path: str) -> bool:
    low = path.lower()
    return low.startswith(EXCLUDED_PREFIXES) or low.endswith(EXCLUDED_EXTS)


def main():
    parser = argparse.ArgumentParser(description="Import Nginx access logs into Halo visitor-logs.")
    parser.add_argument("--logs", nargs="+", required=True, help="Nginx access log files (.log or .gz)")
    parser.add_argument("--days", type=int, default=3, help="Number of recent days to import (default: 3)")
    parser.add_argument("--db", default="halo", help="PostgreSQL database name (default: halo)")
    parser.add_argument(
        "--cache",
        default="/home/halo/.halo2/visitor-logs-geo-cache.json",
        help="Path to GeoIP cache JSON file",
    )
    args = parser.parse_args()

    tz_local = datetime.timezone(datetime.timedelta(hours=8))
    cutoff_date = datetime.datetime.now(tz_local).date() - datetime.timedelta(days=max(1, args.days) - 1)

    raw_hits = []
    for log_path in args.logs:
        if not os.path.exists(log_path):
            continue
        opener = gzip.open if log_path.endswith(".gz") else open
        with opener(log_path, "rt", encoding="utf-8", errors="replace") as fh:
            for line in fh:
                m = LOG_RE.match(line)
                if not m:
                    continue
                ip, ts_str, method, req_path, status, _ref, ua = m.groups()
                if method != "GET" or status not in ("200", "304"):
                    continue
                dt = datetime.datetime.strptime(ts_str, "%d/%b/%Y:%H:%M:%S %z")
                if dt.astimezone(tz_local).date() < cutoff_date:
                    continue
                clean_path = req_path.split("?", 1)[0]
                if should_exclude_path(clean_path) or is_private(ip):
                    continue
                raw_hits.append((dt.astimezone(datetime.timezone.utc), ip, clean_path, ua))

    raw_hits.sort(key=lambda x: x[0])

    deduped = []
    last_seen = {}
    for dt_utc, ip, clean_path, ua in raw_hits:
        key = (ip, clean_path)
        prev = last_seen.get(key)
        if prev is not None and (dt_utc - prev).total_seconds() < 60:
            continue
        last_seen[key] = dt_utc
        deduped.append((dt_utc, ip, clean_path, ua))

    cache = {}
    if os.path.exists(args.cache):
        try:
            with open(args.cache, "r", encoding="utf-8") as fh:
                cache = json.load(fh)
        except Exception:
            cache = {}

    unique_ips = sorted({ip for _dt, ip, _p, _ua in deduped})
    missing_ips = [ip for ip in unique_ips if ip not in cache or not cache[ip].get("city")]
    for i in range(0, len(missing_ips), 100):
        batch = missing_ips[i : i + 100]
        req = urllib.request.Request(
            "http://ip-api.com/batch?lang=zh-CN&fields=status,country,regionName,city,isp,query",
            data=json.dumps(batch).encode("utf-8"),
            headers={"Content-Type": "application/json"},
            method="POST",
        )
        try:
            with urllib.request.urlopen(req, timeout=12) as resp:
                for row in json.loads(resp.read().decode("utf-8")):
                    q = row.get("query")
                    if not q:
                        continue
                    if row.get("status") == "success":
                        country = row.get("country", "")
                        region = row.get("regionName", "")
                        raw_city = row.get("city", "")
                        cache[q] = {
                            "country": country,
                            "region": region,
                            "city": format_display_city(country, region, raw_city),
                            "isp": row.get("isp", ""),
                        }
                    else:
                        cache[q] = {"country": "", "region": "", "city": "未知", "isp": ""}
        except Exception as exc:
            print(f"GeoIP batch warning at offset {i}: {exc}")
        if i + 100 < len(missing_ips):
            time.sleep(1.5)

    os.makedirs(os.path.dirname(args.cache), exist_ok=True)
    tmp_cache = args.cache + ".tmp"
    with open(tmp_cache, "w", encoding="utf-8") as fh:
        json.dump(cache, fh, ensure_ascii=False, indent=2)
    os.replace(tmp_cache, args.cache)

    sql_lines = ["BEGIN;"]
    date_counts = collections.Counter()
    for dt_utc, ip, clean_path, ua in deduped:
        iso_ts = dt_utc.strftime("%Y-%m-%dT%H:%M:%SZ")
        date_counts[dt_utc.astimezone(tz_local).strftime("%Y-%m-%d")] += 1
        digest = hashlib.sha256(f"{iso_ts}|{ip}|{clean_path}".encode("utf-8")).hexdigest()[:16]
        rec_name = f"import-{digest}"
        ext_key = f"/registry/visitorlogs.clem.dev/visitorrecords/{rec_name}"
        dev_model, os_name, browser, is_bot = parse_device(ua)
        geo = cache.get(ip, {"country": "", "region": "", "city": "未知", "isp": ""})
        payload = {
            "apiVersion": "visitorlogs.clem.dev/v1alpha1",
            "kind": "VisitorRecord",
            "metadata": {"name": rec_name, "creationTimestamp": iso_ts},
            "spec": {
                "ip": ip,
                "visitedAt": iso_ts,
                "country": geo.get("country", ""),
                "region": geo.get("region", ""),
                "city": geo.get("city", "未知"),
                "isp": geo.get("isp", ""),
                "deviceModel": dev_model,
                "os": os_name,
                "browser": browser,
                "path": clean_path,
                "userAgent": ua,
                "source": "NGINX_IMPORT",
                "bot": is_bot,
            },
        }
        hex_json = json.dumps(payload, ensure_ascii=False).encode("utf-8").hex()
        sql_lines.append(
            f"INSERT INTO extensions (name, data, version) "
            f"VALUES ('{ext_key}', decode('{hex_json}', 'hex'), 0) "
            f"ON CONFLICT (name) DO NOTHING;"
        )
    sql_lines.append("COMMIT;")

    proc = subprocess.run(
        ["sudo", "-u", "postgres", "psql", "-d", args.db, "-v", "ON_ERROR_STOP=1", "-f", "-"],
        input="\n".join(sql_lines),
        text=True,
        capture_output=True,
    )
    if proc.returncode != 0:
        raise RuntimeError(proc.stderr)

    print("Imported records:", len(deduped), "unique IPs:", len(unique_ips), "by date:", dict(sorted(date_counts.items())))


if __name__ == "__main__":
    main()
