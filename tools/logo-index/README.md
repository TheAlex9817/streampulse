# Public channel logo index

`app/src/main/assets/public_channel_logos.tsv` maps a normalized channel name to
a logo URL from the [iptv-org](https://github.com/iptv-org/iptv) project. The app
uses it only when a provider's own artwork is missing or fails to load, and falls
back to the coloured initials tile when there is no confident match.

Regenerate the asset with:

```bash
python3 tools/logo-index/generate.py
```

The script downloads `channels.json` and `logos.json` from the iptv-org API and
writes one line per `(key, country)`:

```
normalizedKey<TAB>country<TAB>url
```

Normalization is intentionally shared with
`core/data/logo/PublicLogoIndex.kt`: if you change one side, change the other or
the lookups stop matching. Only raster logos are kept (Coil has no SVG decoder),
and the largest in-use logo wins when a channel publishes several.

The iptv-org dataset has no artwork for the main Movistar LaLiga multiplexes
(only LaLiga 1/8/9/10), so the script adds a small curated block with the official
Wikimedia logo for `M+ LaLiga`, `M+ LaLiga 2..7` and the main Movistar sports
channels. Those rows are the `curated` dict in `generate.py`; remove them only if
the upstream dataset starts publishing the same logos.

Real lists mix several shapes: `|ES| M+ LaLiga`, `CINE HD | SHOWTIME`,
`URUGUAY HD | VTV` and `TIGO SPORTS | BOLIVIA`. The lookup tries the full name,
the first segment and the last segment, reads the country from either edge, and
drops a trailing country word (`FOX SPORTS 2 ARGENTINA` → `fox sports 2`).
Known dead Imgur URLs (they answer 200 with `removed.png`, so Coil cannot detect
them) are filtered out at build time.
