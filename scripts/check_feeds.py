#!/usr/bin/env python3
"""Kiểm tra RSS hằng ngày; link hỏng thì tự tìm link mới trên chính trang báo.
Hỗ trợ .rss, .xml, /feed/, /rss/, thẻ <link rel="alternate" type="application/rss+xml">,
giữ nguyên các báo dùng tường lửa JS cookie (như Lao Động vì app Android có WebView ẩn).
"""
import gzip
import json
import os
import re
import sys
import time
import urllib.request
import xml.etree.ElementTree as ET
from email.utils import parsedate_to_datetime
from urllib.parse import urljoin, urlparse

PATH, MAX_AGE_DAYS = "app/src/main/assets/papers.json", 7
LIVE, FIXES = "trang-thai/papers.json", "trang-thai/fixes.json"
USER_AGENT = "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

# Các dạng RSS/Atom hợp lệ khi tự dò link thay thế
FEED_HREF_RE = re.compile(
    r'href=["\']([^"\']*(?:\.rss|\.xml|/feed/?|/rss/?)(?:\?[^"\']*)?)["\']',
    re.IGNORECASE,
)
ALT_LINK_RE = re.compile(
    r'<link[^>]+type=["\']application/(?:rss|atom)\+xml["\'][^>]+href=["\']([^"\']+)["\']'
    r'|<link[^>]+href=["\']([^"\']+)["\'][^>]+type=["\']application/(?:rss|atom)\+xml["\']',
    re.IGNORECASE,
)


def is_js_challenge(raw: bytes) -> bool:
    if len(raw) > 8000:
        return False
    text = raw.decode("utf-8", "ignore").lower()
    return "document.cookie" in text and "<script" in text


def get(url: str) -> tuple[bytes, str]:
    req = urllib.request.Request(
        url,
        headers={
            "User-Agent": USER_AGENT,
            "Accept": "application/rss+xml, application/atom+xml, application/xml, text/xml, text/html;q=0.8, */*;q=0.5",
            "Accept-Encoding": "gzip",
        },
    )
    with urllib.request.urlopen(req, timeout=20) as r:
        final_url = r.geturl()
        if not final_url.startswith("https://"):
            raise ValueError("chuyển hướng ra ngoài https")
        data = r.read(3_000_000)
        if r.headers.get("Content-Encoding", "").lower() == "gzip":
            data = gzip.decompress(data)
        return data, final_url


def check_status(url: str) -> str:
    """Trả về 'ok', 'js_challenge', hoặc 'dead'."""
    try:
        raw, _ = get(url)
    except Exception:
        return "dead"
    if is_js_challenge(raw):
        return "js_challenge"
    return "ok" if parse_alive(raw) else "dead"


def parse_alive(raw: bytes) -> bool:
    try:
        root = ET.fromstring(raw.strip())
    except Exception:
        return False
    items = root.findall(".//item")
    if not items:
        # Hỗ trợ thêm Atom <entry> nếu có
        items = [el for el in root.iter() if el.tag.endswith("}entry") or el.tag == "entry"]
    if not items:
        return False
    dates = []
    for item in items:
        raw_date = (item.findtext("pubDate") or "").strip()
        if not raw_date:
            continue
        try:
            raw_date = re.sub(r"(\+07|GMT\+7)$", "+0700", raw_date)
            dates.append(parsedate_to_datetime(raw_date).timestamp())
        except Exception:
            pass
    # Ngày không đọc được thì chỉ cần có bài
    return not dates or time.time() - max(dates) < MAX_AGE_DAYS * 86400


def alive(url: str) -> bool:
    return check_status(url) == "ok"


def feed_slug(url: str) -> str:
    path = urlparse(url).path.rstrip("/")
    last = path.rsplit("/", 1)[-1] if path else ""
    return re.sub(r"\.(rss|xml)$", "", last, flags=re.IGNORECASE).lower()


def sub_prefix(url: str) -> str:
    """Giữ tiền tố nhánh riêng (ví dụ /nld/ của Người Lao Động) để không nhầm với Tuổi Trẻ."""
    parts = [p for p in urlparse(url).path.split("/") if p]
    if len(parts) >= 2 and parts[0].lower() not in ("rss", "feed"):
        return f"/{parts[0].lower()}/"
    return "/"


def candidate_pages(old: str) -> list[str]:
    parsed = urlparse(old)
    host = parsed.netloc
    prefix = sub_prefix(old)
    pages = []
    if prefix != "/":
        pages.extend([
            f"https://{host}{prefix}rss.htm",
            f"https://{host}{prefix}rss.html",
            f"https://{host}{prefix}rss",
            f"https://{host}{prefix}",
        ])
    pages.extend([
        f"https://{host}/rss",
        f"https://{host}/rss.html",
        f"https://{host}/rss.htm",
        f"https://{host}/index.rss",
        f"https://{host}/rss/",
        f"https://{host}/feed/",
        f"https://{host}/",
    ])
    # Giữ thứ tự, bỏ trùng
    return list(dict.fromkeys(pages))


def extract_feed_links(html: str, base_url: str, host: str, prefix: str) -> list[str]:
    raw_links = []
    for m in ALT_LINK_RE.finditer(html):
        href = m.group(1) or m.group(2)
        if href:
            raw_links.append(href.strip())
    for m in FEED_HREF_RE.finditer(html):
        raw_links.append(m.group(1).strip())
    out = []
    seen = set()
    for href in raw_links:
        if href.startswith(("javascript:", "mailto:", "#")):
            continue
        url = urljoin(base_url, href)
        p = urlparse(url)
        if p.scheme != "https" or p.netloc != host:
            continue
        if prefix != "/" and not p.path.lower().startswith(prefix):
            continue
        if url not in seen:
            seen.add(url)
            out.append(url)
    return out


def is_matching_feed(old: str, candidate: str) -> bool:
    if candidate == old:
        return False
    old_slug = feed_slug(old)
    new_slug = feed_slug(candidate)
    if not old_slug or not new_slug:
        return False
    if old_slug == new_slug:
        return True
    if re.fullmatch(re.escape(old_slug) + r"(-\d+)?", new_slug):
        return True
    # Nhóm tương đương cho trang chủ / tin mới / feed chung
    home_aliases = {"home", "trang-chu", "tin-moi", "tin-moi-nhat", "index", "rss", "feed"}
    if old_slug in home_aliases and new_slug in home_aliases:
        return True
    return False


def discover(old: str) -> str | None:
    """Chỉ nhận link cùng tên miền (và cùng nhánh con nếu có), khớp chuyên mục và đang sống."""
    host = urlparse(old).netloc
    prefix = sub_prefix(old)
    tested = set()
    for page in candidate_pages(old):
        try:
            raw, final_url = get(page)
        except Exception:
            continue
        if is_js_challenge(raw):
            continue
        html = raw.decode("utf-8", "ignore")
        for url in extract_feed_links(html, final_url, host, prefix):
            if url in tested or not is_matching_feed(old, url):
                continue
            tested.add(url)
            if alive(url):
                return url
    return None


def read_json(path: str, default):
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except (OSError, ValueError):
        return default


def write_json(path: str, data) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=1)
        f.write("\n")


def main() -> int:
    # PATH là danh sách gốc (bạn sửa được); LIVE là bản app tải; FIXES nhớ link đã sửa
    with open(PATH, encoding="utf-8") as f:
        data = json.load(f)
    fixes = read_json(FIXES, {})
    broken = []
    skipped_js = []
    repaired = []

    def check_one(name: str, original: str) -> str:
        url = fixes.get(original, original)
        status = check_status(url)
        if status == "js_challenge":
            skipped_js.append(f"{name}: {url}")
            print("TẠM BỎ QUA (tường lửa JS, app Android dùng WebView ẩn):", name, url)
        elif status != "ok":
            if url != original and check_status(original) == "ok":
                url = original
                del fixes[original]
                print("KHÔI PHỤC LINK GỐC:", name, original)
            else:
                new = discover(url)
                if new:
                    url = fixes[original] = new
                    repaired.append(f"{name}: {original} -> {new}")
                    print("ĐÃ TỰ SỬA:", name, original, "->", new)
                else:
                    broken.append(f"{name}: {url}")
        return url

    for name, feeds in data["papers"]:
        for cat, original_val in feeds.items():
            if isinstance(original_val, list):
                checked_list = []
                for original in original_val:
                    u = check_one(name, original)
                    if u not in checked_list:
                        checked_list.append(u)
                feeds[cat] = checked_list
            else:
                feeds[cat] = check_one(name, original_val)

    write_json(LIVE, data)
    write_json(FIXES, fixes)
    if repaired:
        print("TỔNG KẾT ĐÃ SỬA:", *repaired, sep="\n  ")
    if skipped_js:
        print("TỔNG KẾT JS CHALLENGE:", *skipped_js, sep="\n  ")
    print("CẦN XEM:", *broken, sep="\n  ")
    return 1 if broken else 0


if __name__ == "__main__":
    sys.exit(main())
