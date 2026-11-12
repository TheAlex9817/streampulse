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
