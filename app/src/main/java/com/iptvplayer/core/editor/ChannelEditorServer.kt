package com.iptvplayer.core.editor

import com.iptvplayer.core.common.bestEffort
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.sync.LanAddress
import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.data.repo.FavouriteRepository
import com.iptvplayer.core.data.repo.PlaylistRepository
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

/**
 * Edits the channel list from a phone or a PC on the same network.
 *
 * The TV is a terrible keyboard, so hiding a channel, renaming it or starring
 * it happens in a browser. Same trust model as the playlist handoff: a server
 * that only lives while the dialog is open, an unguessable token in the path,
 * LAN addresses only, and a deadline that closes it even if nobody does.
 */
@Singleton
class ChannelEditorServer @Inject constructor(
    private val catalog: CatalogRepository,
    private val playlists: PlaylistRepository,
    private val favourites: FavouriteRepository,
    private val sources: com.iptvplayer.core.data.repo.StreamSourceRepository,
) {

    private var server: ServerSocket? = null

    @Volatile
    private var running = false

    private var token: String = ""

    /** Serves the editor until [stop] or [IDLE_DEADLINE_MS]. Null when it cannot bind. */
    fun start(): String? {
        stop()
        val ip = LanAddress.localIpv4() ?: return null
        val socket = runCatching {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(ip, 0), 8)
            }
        }.getOrElse {
            runCatching { ServerSocket(0) }.getOrNull() ?: return null
        }
        token = randomToken()
        server = socket
        running = true
        val url = "http://$ip:${socket.localPort}/$token/"
        Thread({
            val deadline = System.currentTimeMillis() + IDLE_DEADLINE_MS
            try {
                while (running && System.currentTimeMillis() < deadline) {
                    socket.soTimeout = 30_000
                    val client = runCatching { socket.accept() }.getOrNull() ?: continue
                    client.use { handle(it) }
                }
            } catch (_: Exception) {
                // A closed socket is the normal end of the session.
            } finally {
                running = false
                bestEffort { socket.close() }
            }
        }, "channel-editor").apply {
            isDaemon = true
            start()
        }
        return url
    }

    fun stop() {
        running = false
        bestEffort { server?.close() }
        server = null
    }

    private fun handle(client: java.net.Socket) {
        val reader = BufferedReader(InputStreamReader(client.getInputStream()))
        val requestLine = reader.readLine().orEmpty()
        val parts = requestLine.split(' ')
        val method = parts.getOrNull(0).orEmpty()
        val path = parts.getOrNull(1).orEmpty()
        var contentLength = 0
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            if (line.startsWith("Content-Length:", ignoreCase = true)) {
                contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
            }
        }
        if (!path.startsWith("/$token/")) {
            respond(client, 404, "text/plain", "Not found")
            return
        }
        val route = path.removePrefix("/$token/").substringBefore('?')
        val query = path.substringAfter('?', "").split('&').mapNotNull { pair ->
            val key = pair.substringBefore('=').takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            key to java.net.URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8")
        }.toMap()
        val body = if (contentLength > 0) {
            val buffer = CharArray(contentLength)
            var read = 0
            while (read < contentLength) {
                val n = reader.read(buffer, read, contentLength - read)
                if (n < 0) break
                read += n
            }
            String(buffer, 0, read)
        } else {
            ""
        }
        when {
            method == "GET" && (route.isEmpty() || route == "index.html") ->
                respond(client, 200, "text/html; charset=utf-8", PAGE)
            method == "GET" && route == "api/channels" ->
                respond(
                    client,
                    200,
                    JSON_TYPE,
                    runBlocking {
                        channelsJson(
                            query = query["q"].orEmpty(),
                            offset = query["offset"]?.toIntOrNull() ?: 0,
                            limit = (query["limit"]?.toIntOrNull() ?: PAGE_SIZE).coerceIn(1, 500),
                        )
                    },
                )
            method == "POST" && route == "api/channel" ->
                respond(client, 200, JSON_TYPE, runBlocking { applyJson(body) })
            method == "GET" && route == "api/sources" ->
                respond(
                    client,
                    200,
                    JSON_TYPE,
                    runBlocking { sourcesJson(query["streamId"]?.toLongOrNull() ?: 0L) },
                )
            method == "POST" && route == "api/source" ->
                respond(client, 200, JSON_TYPE, runBlocking { addSourceJson(body) })
            method == "POST" && route == "api/source/delete" ->
                respond(client, 200, JSON_TYPE, runBlocking { deleteSourceJson(body) })
            else -> respond(client, 404, "text/plain", "Not found")
        }
    }

    /**
     * One page of channels, filtered on the server.
     *
     * A 15k-channel playlist is a 2 MB JSON and 15k DOM rows: unusable on a
     * phone. The page asks for a search term and a window instead, and the
     * total tells it whether to offer "load more".
     */
    private suspend fun channelsJson(query: String, offset: Int, limit: Int): String {
        val favs = favourites.all().map { "${it.playlistId}:${it.uid}" }.toSet()
        val term = query.trim()
        val all = ArrayList<Pair<String, Stream>>(512)
        for (playlist in playlists.playlists()) {
            for (stream in catalog.channelsOf(playlist.id, StreamKind.LIVE)) {
                if (term.isEmpty() || stream.displayName.contains(term, ignoreCase = true)) {
                    all += playlist.name to stream
                }
            }
        }
        val page = all.drop(offset).take(limit)
        val rows = buildJsonArray {
            for ((playlistName, stream) in page) {
                add(channelJson(playlistName, stream, "${stream.playlistId}:${stream.uid}" in favs))
            }
        }
        return buildJsonObject {
            put("total", all.size)
            put("channels", rows)
        }.toString()
    }

    private fun channelJson(playlistName: String, stream: Stream, favourite: Boolean): JsonObject =
        buildJsonObject {
            put("id", stream.id)
            put("playlist", playlistName)
            put("name", stream.displayName)
            put("customName", stream.customName.orEmpty())
            put("number", stream.manualNumber ?: stream.channelNumber ?: 0)
            put("hidden", stream.hidden)
            put("favourite", favourite)
            put("tag", stream.tag.orEmpty())
        }

    private suspend fun applyJson(body: String): String {
        val obj = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return """{"ok":false}"""
        val id = obj["id"]?.jsonPrimitive?.long ?: return """{"ok":false}"""
        val stream = catalog.channel(id)?.takeIf { it.kind == StreamKind.LIVE }
            ?: return """{"ok":false}"""
        val customName = obj["customName"]?.jsonPrimitive?.content?.trim()
            ?.takeIf { it.isNotEmpty() }
        val manualNumber = obj["manualNumber"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }
        val hidden = obj["hidden"]?.jsonPrimitive?.boolean ?: stream.hidden
        val favourite = obj["favourite"]?.jsonPrimitive?.boolean ?: false
        val tag = obj["tag"]?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() }
        catalog.setStreamPreferences(
            stream = stream,
            hidden = hidden,
            customName = customName,
            manualNumber = manualNumber,
            tag = tag,
        )
        favourites.setFavourite(stream, favourite)
        return buildJsonObject {
            put("ok", true)
            put("id", id)
        }.toString()
    }

    private suspend fun sourcesJson(streamId: Long): String {
        val stream = catalog.channel(streamId) ?: return """{"sources":[]}"""
        val rows = buildJsonArray {
            for (source in sources.forStream(stream.id)) {
                add(buildJsonObject {
                    put("id", source.id)
                    put("url", source.url)
                })
            }
        }
        return buildJsonObject { put("sources", rows) }.toString()
    }

    private suspend fun addSourceJson(body: String): String {
        val obj = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return """{"ok":false}"""
        val streamId = obj["streamId"]?.jsonPrimitive?.long ?: return """{"ok":false}"""
        val url = obj["url"]?.jsonPrimitive?.content.orEmpty()
        val stream = catalog.channel(streamId) ?: return """{"ok":false}"""
        val added = sources.add(stream.id, url, stream.streamUrl)
        return buildJsonObject { put("ok", added) }.toString()
    }

    private suspend fun deleteSourceJson(body: String): String {
        val obj = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return """{"ok":false}"""
        val id = obj["id"]?.jsonPrimitive?.long ?: return """{"ok":false}"""
        sources.remove(id)
        return """{"ok":true}"""
    }

    private fun respond(
        client: java.net.Socket,
        status: Int,
        contentType: String,
        body: String,
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val reason = if (status == 200) "OK" else "Not Found"
        val out = client.getOutputStream()
        out.write(
            ("HTTP/1.1 $status $reason\r\n" +
                "Content-Type: $contentType\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Cache-Control: no-store\r\n" +
                "Connection: close\r\n\r\n").toByteArray(Charsets.US_ASCII),
        )
        out.write(bytes)
        out.flush()
    }

    private fun randomToken(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private companion object {
        const val IDLE_DEADLINE_MS = 10 * 60 * 1000L
        const val JSON_TYPE = "application/json; charset=utf-8"
        const val PAGE_SIZE = 200

        /**
         * One page, no external assets: the TV may be offline apart from the
         * provider, and the page has to work from a phone on the same LAN.
         */
        val PAGE = """
<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Channels</title>
<style>
 :root { color-scheme: dark; }
 body { margin:0; font-family: system-ui, sans-serif; background:#121212; color:#eee; }
 header { position:sticky; top:0; background:#1c1c1c; padding:12px 16px; display:flex; gap:8px; align-items:center; }
 h1 { font-size:16px; margin:0; flex:1; }
 input[type=search] { flex:1; padding:8px 10px; border-radius:8px; border:1px solid #333; background:#1e1e1e; color:#eee; }
 .row { display:grid; grid-template-columns: 1fr auto; gap:8px; padding:10px 16px; border-bottom:1px solid #222; align-items:center; }
 .name { font-weight:600; }
 .meta { font-size:12px; color:#999; }
 .controls { display:flex; gap:6px; align-items:center; flex-wrap:wrap; }
 .controls input[type=number] { width:64px; padding:6px; border-radius:6px; border:1px solid #333; background:#1e1e1e; color:#eee; }
 .controls input[type=text] { width:130px; padding:6px; border-radius:6px; border:1px solid #333; background:#1e1e1e; color:#eee; }
 button { padding:6px 10px; border-radius:6px; border:1px solid #333; background:#2a2a2a; color:#eee; }
 button.saved { border-color:#2e7d32; color:#81c784; }
 label { display:flex; gap:4px; align-items:center; font-size:13px; color:#bbb; }
 .empty { padding:24px 16px; color:#999; }
 .srcbox { grid-column: 1 / -1; padding:8px 0; }
 .srcbox .src { display:flex; gap:8px; align-items:center; font-size:12px; color:#bbb; padding:4px 0; }
 .srcbox .src span { flex:1; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
 .srcbox .add { display:flex; gap:6px; margin-top:6px; }
 .srcbox input { flex:1; padding:6px; border-radius:6px; border:1px solid #333; background:#1e1e1e; color:#eee; }
</style>
</head>
<body>
<header>
  <h1>Channels</h1>
  <input id="q" type="search" placeholder="Filter by name">
</header>
<div id="list"><div class="empty">Loading…</div></div>
<script>
let channels = [];
let total = 0;
let offset = 0;
const PAGE = 200;
const list = document.getElementById('list');
const q = document.getElementById('q');
let timer = null;
async function toggleSources(c, box) {
  if (!box.hidden) { box.hidden = true; return; }
  box.hidden = false;
  box.innerHTML = '<div class="empty">Loading…</div>';
  const data = await (await fetch('api/sources?streamId=' + c.id)).json();
  box.innerHTML = '';
  for (const src of data.sources || []) {
    const line = document.createElement('div');
    line.className = 'src';
    const text = document.createElement('span');
    text.textContent = src.url;
    const del = document.createElement('button');
    del.textContent = 'Delete';
    del.onclick = async () => {
      await fetch('api/source/delete', { method:'POST', headers:{'Content-Type':'application/json'}, body: JSON.stringify({ id: src.id }) });
      line.remove();
    };
    line.append(text, del);
    box.appendChild(line);
  }
  const add = document.createElement('div');
  add.className = 'add';
  const input = document.createElement('input');
  input.placeholder = 'http://server/other-line.ts';
  const button = document.createElement('button');
  button.textContent = 'Add';
  button.onclick = async () => {
    const res = await (await fetch('api/source', { method:'POST', headers:{'Content-Type':'application/json'}, body: JSON.stringify({ streamId: c.id, url: input.value }) })).json();
    if (res.ok) { input.value = ''; toggleSources(c, box); toggleSources(c, box); }
    else { input.style.borderColor = '#c62828'; }
  };
  add.append(input, button);
  box.appendChild(add);
}

function load(reset) {
  if (reset) { offset = 0; channels = []; list.innerHTML = '<div class="empty">Loading…</div>'; }
  const params = new URLSearchParams({ q: q.value.trim(), offset: String(offset), limit: String(PAGE) });
  fetch('api/channels?' + params).then(r => r.json()).then(d => {
    total = d.total || 0;
    const page = d.channels || [];
    offset += page.length;
    channels = channels.concat(page);
    render(page);
  }).catch(() => { list.innerHTML = '<div class="empty">Could not load the channel list.</div>'; });
}
function render(page) {
  if (offset === page.length) list.innerHTML = '';
  if (!channels.length) { list.innerHTML = '<div class="empty">No channels match.</div>'; return; }
  for (const c of page) list.appendChild(row(c));
  let more = document.getElementById('more');
  if (offset < total) {
    if (!more) {
      more = document.createElement('button');
      more.id = 'more';
      more.textContent = 'Load more';
      more.style.margin = '12px 16px';
      more.onclick = () => load(false);
      list.appendChild(more);
    } else {
      list.appendChild(more);
    }
  } else if (more) {
    more.remove();
  }
}
function row(c) {
  const el = document.createElement('div');
  el.className = 'row';
  el.innerHTML = `
    <div>
      <div class="name"></div>
      <div class="meta"></div>
    </div>
    <div class="controls">
      <input type="text" class="rename" placeholder="Rename">
      <input type="number" class="num" min="0" placeholder="No.">
      <label><input type="checkbox" class="fav"> Favourite</label>
      <label><input type="checkbox" class="hide"> Hidden</label>
      <button class="save">Save</button>
      <button class="sources">Sources</button>
    </div>
    <div class="srcbox" hidden></div>`;
  const srcButton = el.querySelector('.sources');
  const srcBox = el.querySelector('.srcbox');
  srcButton.onclick = () => toggleSources(c, srcBox);
  el.querySelector('.name').textContent = c.name;
  el.querySelector('.meta').textContent = c.playlist;
  const rename = el.querySelector('.rename');
  rename.value = c.customName || '';
  const num = el.querySelector('.num');
  num.value = c.number || '';
  const fav = el.querySelector('.fav');
  fav.checked = !!c.favourite;
  const hide = el.querySelector('.hide');
  hide.checked = !!c.hidden;
  const save = el.querySelector('.save');
  save.onclick = async () => {
    const body = {
      id: c.id,
      customName: rename.value.trim(),
      manualNumber: Number(num.value) || 0,
      hidden: hide.checked,
      favourite: fav.checked,
      tag: c.tag || ''
    };
    const res = await fetch('api/channel', { method:'POST', headers:{'Content-Type':'application/json'}, body: JSON.stringify(body) });
    const data = await res.json();
    if (data.ok) {
      c.customName = body.customName;
      c.number = body.manualNumber;
      c.hidden = body.hidden;
      c.favourite = body.favourite;
      save.textContent = 'Saved';
      save.classList.add('saved');
      setTimeout(() => { save.textContent = 'Save'; save.classList.remove('saved'); }, 1200);
    }
  };
  return el;
}
q.addEventListener('input', () => {
  clearTimeout(timer);
  timer = setTimeout(() => load(true), 250);
});
load(true);
</script>
</body>
</html>
"""
    }
}
