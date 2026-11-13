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

# Prefixes the provider puts before "|": a country ("URUGUAY HD | VTV") or a
# category ("CINE HD | SHOWTIME"). Only the country ones are useful for the
# lookup; the rest are dropped with the prefix itself.
COUNTRY_NAMES = {
    "uruguay": "uy", "chile": "cl", "argentina": "ar", "mexico": "mx",
    "colombia": "co", "peru": "pe", "bolivia": "bo", "ecuador": "ec",
    "venezuela": "ve", "paraguay": "py", "panama": "pa", "costa rica": "cr",
    "guatemala": "gt", "honduras": "hn", "el salvador": "sv", "nicaragua": "ni",
    "cuba": "cu", "puerto rico": "pr", "republica dominicana": "do",
    "republica domin": "do", "espana": "es", "brasil": "br", "usa": "us",
    "us": "us", "canada": "ca", "uk": "uk", "france": "fr", "italia": "it",
    "germany": "de", "portugal": "pt", "netherlands": "nl", "belgium": "be",
    "australia": "au", "au": "au", "japan": "jp", "china": "cn", "india": "in",
    "saudi arabia": "sa", "sa": "sa", "egypt": "eg", "eg": "eg", "iraq": "iq",
    "iq": "iq", "iran": "ir", "israel": "il", "lebanon": "lb", "lb": "lb",
    "algeria": "dz", "dz": "dz", "syria": "sy", "sy": "sy", "yemen": "ye",
    "ye": "ye", "morocco": "ma", "tunisia": "tn", "zimbabwe": "zw",
}


def strip_accents(value: str) -> str:
    return "".join(c for c in unicodedata.normalize("NFD", value) if unicodedata.category(c) != "Mn")


def segments(name: str):
    return [p.strip() for p in (name or "").split("|") if p.strip()]


def country_of(name: str) -> str | None:
    """Country code from `|ES| ...`, `ES - ...`, `URUGUAY HD | ...` or `... | BOLIVIA`."""
    match = COUNTRY_PREFIX.match(name or "")
    if match:
        return match.group(1).lower()
    parts = segments(name)
    candidates = ([parts[0]] if parts else []) + ([parts[-1]] if parts else [])
    for part in candidates:
        cleaned = strip_accents(part).lower()
        cleaned = re.sub(r"\b(hd|fhd|uhd|sd|local)\b", " ", cleaned).strip()
        if cleaned in COUNTRY_NAMES:
            return COUNTRY_NAMES[cleaned]
    return None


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


def _drop_trailing_country(key: str) -> str | None:
    tokens = key.split()
    if len(tokens) > 1 and tokens[-1] in COUNTRY_NAMES and len(tokens[-1]) > 2:
        return " ".join(tokens[:-1])
    return None


def variants(name: str):
    keys = {normalize(name)}
    parts = segments(name)
    if parts:
        keys.add(normalize(parts[0]))
        keys.add(normalize(parts[-1]))
    for key in list(keys):
        dropped = _drop_trailing_country(key)
        if dropped:
            keys.add(dropped)
    out = set()
    for key in keys:
        if key:
            out.add(key)
            out.add(key.replace(" ", ""))
    return sorted(out)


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
    campeones = "https://upload.wikimedia.org/wikipedia/commons/thumb/e/ec/Movistar_Liga_de_Campeones.svg/960px-Movistar_Liga_de_Campeones.svg.png"
    dazn_laliga = "https://i.postimg.cc/qRkxSrkG/768px-DAZN-La-Liga-logo-svg.png"
    curated = {
        "M+ LaLiga": laliga,
        "M+ LaLiga 2": laliga,
        "M+ LaLiga 3": laliga,
        "M+ LaLiga 4": laliga,
        "M+ LaLiga 5": laliga,
        "M+ LaLiga 6": laliga,
        "M+ LaLiga 7": laliga,
        "M+ LaLiga UHD": laliga,
        "M+ Liga Campeones": campeones,
        "M+ Deportes": "https://upload.wikimedia.org/wikipedia/commons/thumb/3/32/Movistar_Deportes.svg/960px-Movistar_Deportes.svg.png",
        "M+ Fútbol": "https://upload.wikimedia.org/wikipedia/commons/thumb/f/f1/Movistar_F%C3%BAtbol.svg/960px-Movistar_F%C3%BAtbol.svg.png",
        "M+ Formula 1": "https://upload.wikimedia.org/wikipedia/commons/thumb/b/bf/Movistar_Formula_1.svg/960px-Movistar_Formula_1.svg.png",
        "M+ Golf": "https://upload.wikimedia.org/wikipedia/commons/thumb/0/02/Movistar_Golf.svg/960px-Movistar_Golf.svg.png",
        "M+ MotoGP": "https://upload.wikimedia.org/wikipedia/commons/thumb/e/e5/Movistar_Moto_GP.svg/960px-Movistar_Moto_GP.svg.png",
        "M+ Partidazo": "https://upload.wikimedia.org/wikipedia/commons/thumb/d/dc/Movistar_Partidazo.svg/960px-Movistar_Partidazo.svg.png",
    }
    # M+ Liga Campeones 2..19 are not in the dataset either.
    for n in range(2, 20):
        curated[f"M+ Liga Campeones {n}"] = campeones
    for name, url in curated.items():
        rows.setdefault((normalize(name), "es"), url)

    # Imgur answers these with a 200 redirect to removed.png, so Coil cannot
    # detect the failure with onError: drop them at build time and let the
    # channel fall back to its initials tile instead of a "removed" image.
    broken = {
        "https://i.imgur.com/sU8UPPY.png",
        "https://i.imgur.com/qS30XxB.png",
        "https://i.imgur.com/0JufwBJ.png",
        "https://i.imgur.com/gGbcFNA.png",
        "https://i.imgur.com/mfZExZx.png",
    }
    rows = {k: v for k, v in rows.items() if v not in broken}

    # The DAZN LaLiga 2 logo shipped by the dataset is a removed Imgur image;
    # use the valid DAZN LaLiga mark for the Spanish multiplexes instead.
    for n in range(2, 6):
        rows[(normalize(f"DAZN LaLiga {n}"), "es")] = dazn_laliga

    out = os.path.abspath(args.out)
    os.makedirs(os.path.dirname(out), exist_ok=True)
    with open(out, "w", encoding="utf-8") as f:
        for (key, country), url in sorted(rows.items()):
            f.write(f"{key}\t{country}\t{url}\n")
    print(f"wrote {len(rows)} rows to {out} ({os.path.getsize(out)} bytes)")


if __name__ == "__main__":
    main()
