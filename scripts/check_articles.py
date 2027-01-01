#!/usr/bin/env python3
"""Kiểm tra chất lượng bóc tách bài báo dựa trên app/src/main/assets/article_rules.json
và xuất bản trang-thai/article_rules.json để ứng dụng tự cập nhật từ GitHub Raw.
Không làm hỏng workflow nếu báo dùng tường lửa JS/WAF chặn bot trên runner Linux.
"""
import gzip
import json
import os
import re
import sys
import urllib.request
import xml.etree.ElementTree as ET
from urllib.parse import urlparse

PAPERS_PATH = "app/src/main/assets/papers.json"
RULES_PATH = "app/src/main/assets/article_rules.json"
LIVE_RULES_PATH = "trang-thai/article_rules.json"
USER_AGENT = (
    "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
)
MIN_EXPECTED_CHARS = 350


def is_js_challenge(raw: bytes) -> bool:
    if len(raw) > 8000:
        return False
    text = raw.decode("utf-8", "ignore").lower()
    return "document.cookie" in text and "<script" in text


def fetch(url: str) -> bytes:
    req = urllib.request.Request(
        url,
        headers={
            "User-Agent": USER_AGENT,
            "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Accept-Encoding": "gzip",
        },
    )
    with urllib.request.urlopen(req, timeout=20) as resp:
        data = resp.read(2_500_000)
        if resp.headers.get("Content-Encoding", "").lower() == "gzip":
            data = gzip.decompress(data)
        return data


def first_article_url(feed_url: str) -> str:
    raw = fetch(feed_url)
    if is_js_challenge(raw):
        return ""
    root = ET.fromstring(raw.strip())
    for item in root.findall(".//item"):
        link = (item.findtext("link") or "").strip()
        if link.startswith("https://"):
            return link
    for el in root.iter():
        if el.tag.endswith("}entry") or el.tag == "entry":
            for child in el:
                if child.tag.endswith("}link") or child.tag == "link":
                    href = (child.attrib.get("href") or child.text or "").strip()
                    if href.startswith("https://"):
                        return href
    return ""


def normalize_host(url: str) -> str:
    host = (urlparse(url).hostname or "").lower()
    return host[4:] if host.startswith("www.") else host


def find_rule(rules: dict, host: str):
    if host in rules:
        return host, rules[host]
    parts = host.split(".")
    for i in range(1, len(parts) - 1):
        parent = ".".join(parts[i:])
        if parent in rules:
            return parent, rules[parent]
    return "", None


def estimate_article_text_len(html: str) -> tuple[int, int]:
    """Trả về (json_ld_len, paragraph_len) làm chỉ số kiểm tra nhanh không cần thư viện ngoài."""
    ld_len = 0
    m = re.search(r'"articleBody"\s*:\s*"((?:\\.|[^"\\]){80,})"', html, re.IGNORECASE | re.DOTALL)
    if m:
        ld_len = len(m.group(1))
    stripped = re.sub(r"(?is)<(script|style|noscript|svg|nav|footer|aside|form)[^>]*>.*?</\1>", " ", html)
    paras = re.findall(r"(?is)<p\b[^>]*>(.*?)</p>", stripped)
    p_len = 0
    for p in paras:
        txt = re.sub(r"(?s)<[^>]+>", " ", p)
        txt = re.sub(r"\s+", " ", txt).strip()
        if len(txt) >= 40:
            p_len += len(txt)
    return ld_len, p_len


def main() -> int:
    with open(RULES_PATH, encoding="utf-8") as f:
        rules_data = json.load(f)
    rules = rules_data.get("rules", {})

    # Xuất bản trang-thai/article_rules.json cho ứng dụng tự cập nhật từ GitHub Raw
    os.makedirs(os.path.dirname(LIVE_RULES_PATH), exist_ok=True)
    with open(LIVE_RULES_PATH, "w", encoding="utf-8") as f:
        json.dump(rules_data, f, ensure_ascii=False, indent=2)
        f.write("\n")

    with open(PAPERS_PATH, encoding="utf-8") as f:
        papers_data = json.load(f)

    ok_count = 0
    warn_list = []
    skip_list = []

    for name, feeds in papers_data.get("papers", []):
        raw_feed = feeds.get("0") or next(iter(feeds.values()), "")
        feed_url = raw_feed[0] if isinstance(raw_feed, list) else raw_feed
        if not feed_url:
            continue
        try:
            art_url = first_article_url(feed_url)
        except Exception as exc:
            skip_list.append(f"{name}: không đọc được RSS ({exc})")
            continue
        if not art_url:
            skip_list.append(f"{name}: RSS dùng JS challenge hoặc trống")
            continue
        host = normalize_host(art_url)
        rule_key, rule = find_rule(rules, host)
        if not rule:
            warn_list.append(f"{name}: THIẾU RULE cho host {host}")
            continue
        try:
            raw_html = fetch(art_url)
        except Exception as exc:
            skip_list.append(f"{name}: chặn HTTP/mạng ({exc})")
            continue
        if is_js_challenge(raw_html):
            skip_list.append(f"{name}: JS challenge ({host})")
            continue
        html = raw_html.decode("utf-8", "ignore")
        ld_len, p_len = estimate_article_text_len(html)
        best = max(ld_len, p_len)
        if best >= MIN_EXPECTED_CHARS:
            ok_count += 1
            print(f"OK   {name:22s} [{rule_key}] p_len={p_len} ld_len={ld_len}")
        else:
            warn_list.append(f"{name} [{rule_key}]: bài mới ngắn p_len={p_len} ld_len={ld_len} ({art_url})")

    print(f"\nTỔNG KẾT RULE: OK={ok_count}, BỎ QUA(WAF/JS)={len(skip_list)}, CẢNH BÁO={len(warn_list)}")
    for s in skip_list:
        print("  SKIP:", s)
    for w in warn_list:
        print("  WARN:", w)
    return 0


if __name__ == "__main__":
    sys.exit(main())
