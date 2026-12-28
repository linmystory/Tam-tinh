#!/usr/bin/env python3
"""Kiểm tra danh sách tên miền dự phòng cho đủ 4 nguồn truyện Việt:
- tf  : Truyện Full
- mtc : Mê Truyện Chữ
- ttv : Tàng Thư Viện
- mth : Mê Truyện Hot

Lưu kết quả vào trang-thai/library.json để app (StoryLibrary.kt)
tự ưu tiên tên miền đang sống và cập nhật khi có chuyển hướng HTTPS hợp lệ.
Lưu ý: Không tự tìm tên miền lạ theo từ khóa trên web để tránh trỏ nhầm trang giả mạo;
chỉ kiểm tra trong danh sách gốc/cũ hoặc chuyển hướng HTTPS đúng cấu trúc truyện.
"""
import datetime
import json
import os
import re
import sys
import urllib.error
import urllib.request
from urllib.parse import urlparse

LIVE = "trang-thai/library.json"
UA = "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

DEFAULT_TF_CATS = [
    ["hot", "Truyện hot"],
    ["moi", "Mới cập nhật"],
    ["full", "Truyện full"],
    ["tien-hiep", "Tiên hiệp"],
    ["kiem-hiep", "Kiếm hiệp"],
    ["ngon-tinh", "Ngôn tình"],
    ["do-thi", "Đô thị"],
    ["huyen-huyen", "Huyền huyễn"],
    ["xuyen-khong", "Xuyên không"],
    ["trinh-tham", "Trinh thám"],
    ["truyen-ngan", "Truyện ngắn"],
]

SOURCES = {
    "tf": {
        "label": "Truyện Full",
        "bases": ["https://truyenfull.live", "https://truyenfull.li", "https://truyenfull.com.co"],
        "search_paths": ["/tim-kiem/?tukhoa=tien"],
        "category_path": "/the-loai/tien-hiep/",
        "pattern": r'truyen-title|list-truyen|id=["\']total-page["\']',
        "cat_pattern": r"truyen-title|list-truyen",
        "default_cats": DEFAULT_TF_CATS,
    },
    "mtc": {
        "label": "Mê Truyện Chữ",
        "bases": ["https://metruyenchu.com.vn"],
        "search_paths": ["/tim-kiem?tukhoa=tien", "/search?q=tien"],
        "category_path": "/danh-sach/truyen-hot",
        "pattern": r'truyen-title|list-truyen|href=["\'][^"\']*chuong-\d+|the-loai',
        "cat_pattern": r'truyen-title|list-truyen|href=["\'][^"\']*truyen|the-loai',
        "default_cats": None,
    },
    "ttv": {
        "label": "Tàng Thư Viện",
        "bases": ["https://tangthuvien.org"],
        "search_paths": ["/truyen?q=tien", "/tim-kiem?keyword=tien"],
        "category_path": "/truyen",
        "pattern": r"doc-truyen|tangthuvien|truyen|chuong",
        "cat_pattern": r"doc-truyen|truyen|chuong",
        "default_cats": None,
    },
    "mth": {
        "label": "Mê Truyện Hot",
        "bases": ["https://metruyenhot.fit"],
        "search_paths": ["/tim-kiem/?tukhoa=tien", "/?s=tien"],
        "category_path": "/the-loai/tien-hiep/",
        "pattern": r'truyen-title|list-truyen|href=["\'][^"\']*chuong-\d+|the-loai',
        "cat_pattern": r'truyen-title|list-truyen|href=["\'][^"\']*truyen|the-loai',
        "default_cats": None,
    },
}


INTERNATIONAL_SOURCES = {
    "ws": ("Wikisource", "https://vi.wikisource.org/w/api.php?action=query&meta=siteinfo&format=json"),
    "gb": ("Project Gutenberg", "https://gutendex.com/books/?page=1"),
    "std": ("Standard Ebooks", "https://standardebooks.org/opds/all"),
    "ol": ("Open Library", "https://openlibrary.org/subjects/fiction.json?limit=1"),
    "ia": ("Internet Archive", "https://archive.org/advancedsearch.php?q=mediatype:texts&rows=1&output=json"),
    "fb": ("Feedbooks", "https://catalog.feedbooks.com/publicdomain/browse/top.atom"),
    "ao3": ("AO3", "https://archiveofourown.org/"),
    "rr": ("Royal Road", "https://www.royalroad.com/fictions/trending"),
}


def check_international(url):
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "*/*"})
    try:
        with urllib.request.urlopen(req, timeout=15) as r:
            status = getattr(r, "status", 200)
            final_url = r.geturl()
            r.read(1024)
            return {"ok": 200 <= status < 400, "status": status, "finalUrl": final_url}
    except urllib.error.HTTPError as e:
        return {"ok": False, "status": e.code, "reason": f"http-{e.code}"}
    except Exception as e:
        return {"ok": False, "reason": str(e)[:120]}

def read_json(path, default):
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except (OSError, ValueError):
        return default


def write_json(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=1)
        f.write("\n")


def unique_https(urls):
    out, seen = [], set()
    for u in urls:
        if not isinstance(u, str) or not u.startswith("https://"):
            continue
        parsed = urlparse(u)
        if parsed.scheme != "https" or not parsed.netloc:
            continue
        origin = f"https://{parsed.netloc}".rstrip("/")
        if origin in seen:
            continue
        seen.add(origin)
        out.append(origin)
    return out


def probe_url(url, pattern):
    req = urllib.request.Request(
        url,
        headers={
            "User-Agent": UA,
            "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Accept-Language": "vi-VN,vi;q=0.9,en;q=0.8",
        },
    )
    try:
        with urllib.request.urlopen(req, timeout=20) as r:
            final_url = r.geturl()
            parsed = urlparse(final_url)
            if parsed.scheme != "https" or not parsed.netloc:
                return {"ok": False, "finalBase": "", "reason": "non-https"}
            html = r.read(1_500_000).decode("utf-8", "ignore")
            final_base = f"https://{parsed.netloc}"
            status = getattr(r, "status", 200)
            if re.search(pattern, html, re.I):
                return {"ok": True, "finalBase": final_base, "status": status}
            return {"ok": False, "finalBase": final_base, "status": status, "reason": "structure-mismatch"}
    except urllib.error.HTTPError as e:
        return {"ok": False, "finalBase": "", "status": e.code, "reason": f"http-{e.code}"}
    except Exception as e:
        return {"ok": False, "finalBase": "", "reason": str(e)[:120]}


def check_source(key, spec, prev_section):
    prev_bases = prev_section.get("bases", []) if isinstance(prev_section, dict) else []
    candidates = unique_https(list(spec["bases"]) + list(prev_bases))
    statuses = []
    alive_bases = []

    for base in candidates:
        last_res = None
        for path in spec["search_paths"]:
            target = f"{base.rstrip('/')}{path}"
            res = probe_url(target, spec["pattern"])
            res["base"] = base
            res["path"] = path
            last_res = res
            if res["ok"]:
                break
        statuses.append(last_res)
        if last_res and last_res["ok"]:
            alive_bases.append(last_res["finalBase"])
            if last_res["finalBase"] != base:
                print(f"[{key}] ĐÃ CHUYỂN HƯỚNG: {base} -> {last_res['finalBase']}")
            else:
                print(f"[{key}] OK: {base}")
        else:
            print(f"[{key}] KHÔNG TRUY CẬP ĐƯỢC: {base} ({(last_res or {}).get('reason', 'unknown')})")

    cat_check = (
        probe_url(f"{alive_bases[0].rstrip('/')}{spec['category_path']}", spec["cat_pattern"])
        if alive_bases
        else {"ok": False, "reason": "no-alive-base"}
    )
    if alive_bases and not cat_check["ok"]:
        print(f"[{key}] CẢNH BÁO: Trang danh mục không khớp cấu trúc ({cat_check.get('reason', 'structure-mismatch')}).")

    ordered = unique_https(alive_bases + candidates)
    section = {
        "bases": ordered,
        "alive": unique_https(alive_bases),
        "categoryCheck": cat_check,
        "status": statuses,
    }
    prev_cats = prev_section.get("cats") if isinstance(prev_section, dict) else None
    if isinstance(prev_cats, list) and prev_cats:
        section["cats"] = prev_cats
    elif spec["default_cats"]:
        section["cats"] = spec["default_cats"]
    return section, bool(alive_bases)


def main():
    prev = read_json(LIVE, {})
    if not isinstance(prev, dict):
        prev = {}

    out = {
        "updatedAt": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
    }
    any_alive = False
    for key, spec in SOURCES.items():
        section, ok = check_source(key, spec, prev.get(key, {}))
        out[key] = section
        if ok:
            any_alive = True

    intl_status = {}
    for key, (label, probe) in INTERNATIONAL_SOURCES.items():
        res = check_international(probe)
        intl_status[key] = {"label": label, **res}
        state_txt = "OK" if res["ok"] else f"CẢNH BÁO ({res.get('reason', res.get('status'))})"
        print(f"[intl:{key}] {label}: {state_txt}")
    out["international"] = intl_status

    write_json(LIVE, out)
    if not any_alive:
        print("CẢNH BÁO: Không xác nhận được tên miền nào trong cả 4 nguồn truyện (có thể do IP CI bị chặn).")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
