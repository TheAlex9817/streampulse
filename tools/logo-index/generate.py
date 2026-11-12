#!/usr/bin/env python3
"""Build app/src/main/assets/public_channel_logos.tsv from the iptv-org API.

The app resolves a channel logo by normalized name when the provider's own
artwork URL is missing or dead. This script downloads the public channel and
logo lists, picks one raster logo per channel, and writes a compact TSV:

    normalizedKey<TAB>country<TAB>url

Keep the normalization here in sync with PublicLogoIndex.normalize().
"""

import argparse
import json
import os
import re
import unicodedata
import urllib.request

CHANNELS_URL = "https://iptv-org.github.io/api/channels.json"
LOGOS_URL = "https://iptv-org.github.io/api/logos.json"

QUALITY = {
    "hd", "fhd", "uhd", "sd", "hdr", "hevc", "4k", "8k", "1080", "720", "540",
    "360", "hq", "lq", "raw", "backup", "pruebas", "test", "plus",
}
STOP = {"de", "del", "la", "el", "los", "las", "y", "and", "the", "of", "por", "para", "en", "a"}
COUNTRY_PREFIX = re.compile(r"^\s*[|\[]\s*([a-z]{2})\s*[|\]]", re.I)


def strip_accents(value: str) -> str:
    return "".join(c for c in unicodedata.normalize("NFD", value) if unicodedata.category(c) != "Mn")


def normalize(name: str) -> str:
    s = strip_accents(name).lower()
    s = re.sub(r"[|\[]\s*[a-z]{2}\s*[|\]]", " ", s)
    s = re.sub(r"^\s*[a-z]{2}\s*[-:]\s+", " ", s)
    s = re.sub(r"\([^)]*\)", " ", s)
    s = re.sub(r"\[[^\]]*\]", " ", s)
    s = s.replace("+", " plus ")
    s = re.sub(r"\bm\b", " movistar ", s)
    s = re.sub(r"[^a-z0-9]+", " ", s)
    edge = {"tv", "channel", "canal"}
    tokens = [
        t for t in s.split()
        if t and t not in QUALITY and t not in STOP and t not in edge
    ]
    return " ".join(tokens)


def variants(name: str):
    base = normalize(name)
    return sorted({v for v in (base, base.replace(" ", "")) if v})


def download(url: str, path: str) -> None:
    if os.path.exists(path):
        return
    print(f"downloading {url}")
    urllib.request.urlretrieve(url, path)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--channels", default="/tmp/iptv-org-channels.json")
    parser.add_argument("--logos", default="/tmp/iptv-org-logos.json")
    parser.add_argument(
        "--out",
        default=os.path.join(os.path.dirname(__file__), "..", "..", "app", "src", "main", "assets", "public_channel_logos.tsv"),
    )
    args = parser.parse_args()

    download(CHANNELS_URL, args.channels)
    download(LOGOS_URL, args.logos)

    best = {}
    with open(args.logos, encoding="utf-8") as f:
        for row in json.load(f):
            channel = row.get("channel")
            fmt = (row.get("format") or "").upper()
            url = row.get("url") or ""
            if not channel or fmt not in {"PNG", "JPEG", "JPG", "WEBP"} or not row.get("in_use"):
                continue
            if url.lower().endswith(".svg"):
                continue
            area = (row.get("width") or 0) * (row.get("height") or 0)
            previous = best.get(channel)
            if previous is None or area > previous[0]:
                best[channel] = (area, url)

    rows = {}
    with open(args.channels, encoding="utf-8") as f:
        for channel in json.load(f):
            url = best.get(channel.get("id"), (0, None))[1]
            if not url:
                continue
            country = (channel.get("country") or "").lower()
            names = [channel.get("name")] + list(channel.get("alt_names") or [])
            for name in names:
                if not name:
                    continue
                for key in variants(name):
                    if len(key) >= 3:
                        rows[(key, country)] = url

    # iptv-org has no artwork for the main Movistar LaLiga multiplexes, only
    # for LaLiga 1/8/9/10. These curated rows fill the gap with the official
    # Wikimedia logo so "M+ LaLiga", "M+ LaLiga 2"... are not left blank.
    laliga = "https://upload.wikimedia.org/wikipedia/commons/thumb/6/66/LaLiga_TV_Por_M%2B_Logo.png/960px-LaLiga_TV_Por_M%2B_Logo.png"
    curated = {
        "movistar laliga": laliga,
        "movistar laliga 2": laliga,
        "movistar laliga 3": laliga,
        "movistar laliga 4": laliga,
        "movistar laliga 5": laliga,
        "movistar laliga 6": laliga,
        "movistar laliga 7": laliga,
        "movistar laliga uhd": laliga,
        "movistar liga de campeones": "https://upload.wikimedia.org/wikipedia/commons/thumb/e/ec/Movistar_Liga_de_Campeones.svg/960px-Movistar_Liga_de_Campeones.svg.png",
        "movistar deportes": "https://upload.wikimedia.org/wikipedia/commons/thumb/3/32/Movistar_Deportes.svg/960px-Movistar_Deportes.svg.png",
        "movistar futbol": "https://upload.wikimedia.org/wikipedia/commons/thumb/f/f1/Movistar_F%C3%BAtbol.svg/960px-Movistar_F%C3%BAtbol.svg.png",
        "movistar formula 1": "https://upload.wikimedia.org/wikipedia/commons/thumb/b/bf/Movistar_Formula_1.svg/960px-Movistar_Formula_1.svg.png",
        "movistar golf": "https://upload.wikimedia.org/wikipedia/commons/thumb/0/02/Movistar_Golf.svg/960px-Movistar_Golf.svg.png",
        "movistar moto gp": "https://upload.wikimedia.org/wikipedia/commons/thumb/e/e5/Movistar_Moto_GP.svg/960px-Movistar_Moto_GP.svg.png",
        "movistar motogp": "https://upload.wikimedia.org/wikipedia/commons/thumb/e/e5/Movistar_Moto_GP.svg/960px-Movistar_Moto_GP.svg.png",
        "movistar partidazo": "https://upload.wikimedia.org/wikipedia/commons/thumb/d/dc/Movistar_Partidazo.svg/960px-Movistar_Partidazo.svg.png",
    }
    for key, url in curated.items():
        rows.setdefault((key, "es"), url)

    out = os.path.abspath(args.out)
    os.makedirs(os.path.dirname(out), exist_ok=True)
    with open(out, "w", encoding="utf-8") as f:
        for (key, country), url in sorted(rows.items()):
            f.write(f"{key}\t{country}\t{url}\n")
    print(f"wrote {len(rows)} rows to {out} ({os.path.getsize(out)} bytes)")


if __name__ == "__main__":
    main()
