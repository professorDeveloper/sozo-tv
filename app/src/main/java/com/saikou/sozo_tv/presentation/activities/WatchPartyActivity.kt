package com.saikou.sozo_tv.presentation.activities

import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.data.extensions.*
import com.saikou.sozo_tv.data.local.pref.ActiveProfileStore
import com.saikou.sozo_tv.data.local.pref.DeviceSessionStore
import com.saikou.sozo_tv.data.remote.party.*
import com.saikou.sozo_tv.data.repository.DeviceAuthRepository
import com.saikou.sozo_tv.engine.player.*
import com.saikou.sozo_tv.engine.torrent.TorrentEngine
import com.saikou.sozo_tv.presentation.screens.play.trackWords
import com.saikou.sozo_tv.utils.AppFailure
import com.saikou.sozo_tv.utils.givenName
import com.saikou.sozo_tv.utils.humanError
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.koin.android.ext.android.get
import org.koin.core.qualifier.named
import kotlin.math.abs

/** A room resolves identity independently on this TV; no signed stream URL leaves the device. */
@androidx.media3.common.util.UnstableApi
class WatchPartyActivity : AppCompatActivity() {
    private lateinit var status: TextView
    private lateinit var roomTitle: TextView
    private lateinit var chatLine: TextView
    private lateinit var lobby: LinearLayout
    private lateinit var roomControls: LinearLayout
    private lateinit var playerView: PlayerView
    private lateinit var rows: LinearLayout
    private lateinit var passingWords: TextView
    private var lastFocus: View? = null
    private var wakingKey: Int? = null
    private val hideRows = Runnable { if (hasWindowFocus()) letPictureAlone() else hideRowsSoon() }
    private val hidePassingWords = Runnable { passingWords.isVisible = false }
    private lateinit var client: WatchPartyClient
    private lateinit var player: ExoPlayer
    private val streamHttp by lazy { StreamHttp(this) }
    private val proxy by lazy { LocalHlsProxy(streamHttp.proxyClient) }
    private val torrent by lazy { TorrentEngine(this) }
    private var torrentHash: String? = null
    private var room = JSONObject()
    private var contentKey = ""
    private var sourceIndex = 0
    private var sources: List<ExtVideoSource> = emptyList()
    private var media: ExtMedia? = null
    private var playback = PartyPlayback(0, false, 1f, 0)
    private var resolveJob: Job? = null
    private var heartbeat: Job? = null
    private var generation = 0
    private var stopped = false
    private var incomingContent: JSONObject? = null
    private var sentIncoming = false
    private val controlButtons = mutableListOf<Button>()
    private val userId get() = get<DeviceSessionStore>().current()?.userId
    private val isHost get() = room.optString("hostUserId") == userId
    private val canControl get() = isHost || !room.optJSONObject("settings").let { it?.optBoolean("onlyHostControls", true) ?: true }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initialContent = runCatching { contentFromIntent() }
        incomingContent = initialContent.getOrNull()
        val top = band(); val bottom = band()
        roomTitle = label(getString(R.string.tv_watch_party_title), 26f); top.addView(roomTitle)
        status = label(initialContent.exceptionOrNull()?.let { humanError(it) } ?: getString(R.string.party_intro), 17f); top.addView(status)
        lobby = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val code = EditText(this).apply { hint = getString(R.string.party_code_hint); setSingleLine(); setTextColor(Color.WHITE); setHintTextColor(Color.LTGRAY); filters = arrayOf(android.text.InputFilter.LengthFilter(12)); inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS }
        lobby.addView(code, LinearLayout.LayoutParams(420, -2))
        lobby.addView(button(getString(R.string.party_join)) { guarded { client.join(code.text.toString()) } })
        lobby.addView(button(getString(R.string.party_create)) { guarded { incomingContent?.let { ensureAllowed(it); client.create(it) } } }.apply { isEnabled = incomingContent != null })
        top.addView(lobby)
        playerView = PlayerView(this).apply { useController = false; isFocusable = false; subtitleView?.setBottomPaddingFraction(SUBTITLES_ABOVE_ROWS) }
        roomControls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; visibility = View.GONE }
        listOf("−10s" to "back", getString(R.string.party_play_pause) to "toggle", "+10s" to "forward").forEach { (text, action) ->
            val b = button(text) {
                if (canControl) {
                    val position = player.currentPosition.coerceAtLeast(0)
                    val target = when (action) { "back" -> (position - 10000).coerceAtLeast(0); "forward" -> position + 10000; else -> position }
                    client.emit("party:control", JSONObject().put("action", if (action == "toggle") { if (player.playWhenReady) "pause" else "play" } else "seek").put("positionSec", target / 1000.0))
                }
            }; controlButtons.add(b); roomControls.addView(b)
        }
        roomControls.addView(button(getString(R.string.source)) { if (sources.isNotEmpty()) { sourceIndex = (sourceIndex + 1) % sources.size; prepareSource() } })
        roomControls.addView(button(getString(R.string.party_leave)) { leaveRoom() })
        roomControls.addView(button(getString(R.string.party_close)) { guarded { if (!isHost) throw AppFailure(R.string.party_error_forbidden, "not the host"); client.closeRoom(); leaveRoom() } })
        bottom.addView(roomControls)
        val social = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        social.addView(button(getString(R.string.party_tracks)) { showTracks() })
        social.addView(button(getString(R.string.party_message)) {
            if (client.code != null) {
                val input = EditText(this).apply { hint = getString(R.string.party_message); filters = arrayOf(android.text.InputFilter.LengthFilter(500)) }
                androidx.appcompat.app.AlertDialog.Builder(this).setTitle(R.string.party_message_title).setView(input)
                    .setPositiveButton(R.string.party_send) { _, _ -> client.emit("party:chat", JSONObject().put("text", input.text.toString()).put("clientId", java.util.UUID.randomUUID().toString())) }
                    .setNegativeButton(android.R.string.cancel, null).show()
            }
        })
        social.addView(button("♥") { client.emit("party:reaction", JSONObject().put("emoji", "❤️")) })
        chatLine = label("", 16f); social.addView(chatLine, LinearLayout.LayoutParams(0, -2, 1f)); bottom.addView(social)
        rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(top); addView(Space(context), LinearLayout.LayoutParams(-1, 0, 1f)); addView(bottom)
        }
        passingWords = label("", 18f).apply { setPadding(24, 12, 24, 12); setBackgroundColor(BAND_COLOR); isVisible = false }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(playerView, FrameLayout.LayoutParams(-1, -1))
            addView(rows, FrameLayout.LayoutParams(-1, -1))
            addView(passingWords, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(48, 48, 48, 0) })
        })
        player = ExoPlayer.Builder(this).setLoadControl(PlayerMemory.loadControl(this).build()).build(); playerView.player = player
        player.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        player.addListener(ScreenAwake(window))
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (sourceIndex + 1 < sources.size) { sourceIndex++; prepareSource() }
                else status.setText(R.string.party_playback_failed)
            }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_READY) applyPlayback() }
            override fun onEvents(player: Player, events: Player.Events) {
                if (!events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED)) return
                // A short stall is not worth covering the picture for; a pause, an error or the end is.
                if (ScreenAwake.needed(player.playWhenReady, player.playbackState)) hideRowsSoon() else showRows()
            }
        })
        val auth = get<DeviceAuthRepository>()
        client = WatchPartyClient({ force -> if (force) auth.refreshNow() else auth.accessToken() }, get<OkHttpClient>(named("authOkHttp")), lifecycleScope, ::onEvent, onStatus = { status.setText(it); showRows() })
        val originalUser = userId
        val originalProfile = get<ActiveProfileStore>().profileId()
        lifecycleScope.launch {
            get<DeviceSessionStore>().session.collect { if (it?.userId != originalUser) { leaveRoom(); status.setText(R.string.party_account_changed) } }
        }
        lifecycleScope.launch {
            get<ActiveProfileStore>().active.collect { if (it?.id != originalProfile) { leaveRoom(); status.setText(R.string.party_profile_changed) } }
        }
        heartbeat = lifecycleScope.launch {
            while (isActive) {
                delay(5000)
                if (isHost && !stopped && player.playbackState == Player.STATE_READY) client.emit("party:heartbeat", JSONObject().put("positionSec", player.currentPosition / 1000.0))
            }
        }
    }

    private fun onEvent(event: String, payload: JSONObject) {
        when (event) {
            "party:state" -> {
                room = payload
                lobby.visibility = View.GONE; roomControls.visibility = View.VISIBLE
                updateMembers()
                acceptPlayback(payload.optJSONObject("playback"))
                val selected = incomingContent
                if (isHost && !sentIncoming && selected != null) {
                    sentIncoming = true; guarded { ensureAllowed(selected); client.emit("party:content", selected) }
                } else acceptContent(payload.optJSONObject("content"))
                controlButtons.firstOrNull { it.isEnabled }?.requestFocus()
            }
            "party:member" -> {
                room.put("members", payload.optJSONArray("members")).put("hostUserId", payload.optString("hostUserId")); updateMembers()
            }
            "party:sync" -> acceptPlayback(payload.optJSONObject("playback"))
            "party:content" -> { acceptPlayback(payload.optJSONObject("playback")); acceptContent(payload.optJSONObject("content")) }
            "party:closed" -> { leaveRoom(); status.setText(R.string.party_closed) }
            "party:chat", "party:reaction" -> {
                val name = payload.optJSONObject("user")?.optString("username").orEmpty().ifBlank { getString(R.string.party_viewer) }
                val said = payload.optString("text").ifEmpty { payload.optString("emoji") }
                chatLine.text = "$name: $said"
                if (!rows.isVisible) {
                    passingWords.text = chatLine.text; passingWords.isVisible = true
                    passingWords.removeCallbacks(hidePassingWords); passingWords.postDelayed(hidePassingWords, ROWS_MS)
                }
            }
            "party:error" -> { status.setText(PartyErrors.words(payload.optString("code"))); showRows() }
        }
    }
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        if (down && event.repeatCount == 0) wakingKey = null
        // The press that brings the buttons back must not also press one of them, or leave the room.
        if (down && !rows.isVisible && wakesRows(event.keyCode)) { wakingKey = event.keyCode; showRows(); return true }
        if (event.keyCode == wakingKey) { if (!down) wakingKey = null; return true }
        if (down) hideRowsSoon()
        return super.dispatchKeyEvent(event)
    }
    private fun showRows() {
        if (!rows.isVisible) {
            rows.isVisible = true; passingWords.isVisible = false
            playerView.subtitleView?.setBottomPaddingFraction(SUBTITLES_ABOVE_ROWS)
            (lastFocus?.takeIf { it.isShown && it.isEnabled } ?: controlButtons.firstOrNull { it.isEnabled })?.requestFocus()
        }
        hideRowsSoon()
    }
    private fun hideRowsSoon() {
        rows.removeCallbacks(hideRows)
        if (player.isPlaying && !lobby.isVisible) rows.postDelayed(hideRows, ROWS_MS)
    }
    private fun letPictureAlone() {
        lastFocus = rows.findFocus(); rows.isVisible = false
        playerView.subtitleView?.setBottomPaddingFraction(androidx.media3.ui.SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION)
    }
    private fun updateMembers() {
        val members = room.optJSONArray("members")
        val online = (0 until (members?.length() ?: 0)).count { members?.optJSONObject(it)?.optBoolean("online") == true }
        roomTitle.text = listOf(getString(R.string.party_room, client.code.orEmpty()), resources.getQuantityString(R.plurals.party_watching, online, online),
            getString(if (isHost) R.string.party_hosting else R.string.party_following)).joinToString("  ·  ")
        controlButtons.forEach { it.isEnabled = canControl }
    }
    private fun acceptPlayback(value: JSONObject?) {
        if (value == null) return
        playback = PartyPlayback.parse(value, SystemClock.elapsedRealtime()); applyPlayback()
    }
    private fun applyPlayback() {
        if (stopped) return
        val target = playback.expected(SystemClock.elapsedRealtime())
        if (abs(player.currentPosition - target) > 1500) player.seekTo(target)
        player.setPlaybackSpeed(playback.rate); player.playWhenReady = playback.playing
    }
    private fun acceptContent(content: JSONObject?) {
        if (content == null || content.optString("mediaRef").isBlank()) { status.setText(R.string.party_waiting_host); return }
        val key = content.optString("provider") + "\u0000" + content.optString("mediaRef")
        if (key == contentKey) return
        contentKey = key; room.put("content", content); sources = emptyList(); player.stop()
        resolveJob?.cancel(); val stamp = ++generation
        resolveJob = lifecycleScope.launch {
            try {
                status.text = content.optString("title").takeIf { it.isNotBlank() }
                    ?.let { getString(R.string.party_opening, it) } ?: getString(R.string.player_loading)
                val provider = content.optString("provider").let { if (it.startsWith("cs:") || it.startsWith("an:") || it.startsWith("sv:")) it else "sv:$it" }
                ensureAllowed(content)
                val resolved = withTimeoutOrNull(120_000) {
                    var ref = content.getString("mediaRef")
                    if (ref.startsWith("direct::")) throw AppFailure(R.string.party_device_link, "the room sent a link of the host's own device")
                    if (ref == content.optString("contentUrl") && provider.startsWith("sv:")) {
                        val detail = ExtensionEngine.shared.load(provider, ref) ?: throw AppFailure(R.string.error_title_load, "the source returned no details")
                        val ep = content.optInt("episode", -1)
                        ref = (detail.episodes.firstOrNull { it.episode == ep } ?: detail.episodes.singleOrNull())?.mediaRef
                            ?: throw AppFailure(R.string.party_episode_unmatched, "no such episode here")
                    }
                    ExtensionEngine.shared.loadLinks(provider, ref)
                } ?: throw AppFailure(R.string.error_timeout, "the source did not answer in 120 s")
                ensureActive(); if (stamp != generation) return@launch
                if (resolved.sources.isEmpty()) throw AppFailure(R.string.player_error_no_video, "the source returned no video")
                media = resolved; sources = resolved.sources; sourceIndex = 0; prepareSource()
            } catch (c: CancellationException) { throw c }
            catch (e: Exception) { contentKey = ""; status.text = humanError(e) }
        }
    }
    private fun prepareSource() {
        val source = sources.getOrNull(sourceIndex) ?: return
        resolveJob?.cancel(); val stamp = ++generation
        resolveJob = lifecycleScope.launch {
            try {
                status.text = getString(R.string.party_opening, givenName(source.quality))
                torrentHash?.let { torrent.drop(it) }; torrentHash = null
                var url = source.videoUrl
                var headers = media?.headers.orEmpty() + source.headers
                var type = source.type
                if (type == "torrent" || url.startsWith("magnet:")) {
                    val stream = torrent.resolve(url, room.optJSONObject("content")?.optInt("episode", -1)?.takeIf { it > 0 })
                    torrentHash = stream.hash; url = stream.url; type = "http"
                }
                if (source.signer != null) url = withContext(Dispatchers.IO) { UrlSigner.signedOrSelf(source.signer, url, headers) }
                if (source.useWebViewSniff || WebViewStreamExtractor.needsExtraction(url, type)) {
                    val sniffed = WebViewStreamExtractor.extract(this@WatchPartyActivity, url, headers) ?: throw AppFailure(R.string.player_error_no_video, "the embedded player gave no stream")
                    url = sniffed.url; headers = sniffed.headers; type = sniffed.playType
                }
                if (source.useLocalProxy || source.dropSegments != null || StreamRequestRules.needsManifestProxy(url)) {
                    url = withContext(Dispatchers.IO) { proxy.register(url, headers,
                        source.localProxy?.let(::JSONObject) ?: JSONObject(), source.requestTransform?.let(::JSONObject) ?: JSONObject(),
                        source.dropSegments) }
                    headers = emptyMap()
                }
                ensureActive(); if (stamp != generation) return@launch
                streamHttp.headers = headers
                val mime = when (type) { "hls" -> MimeTypes.APPLICATION_M3U8; "dash" -> MimeTypes.APPLICATION_MPD; else -> null }
                val subtitles = media?.subtitles.orEmpty().map { sub ->
                    val subUrl = if (sub.headers.isEmpty()) sub.file else withContext(Dispatchers.IO) { proxy.register(sub.file, sub.headers, JSONObject(), JSONObject()) }
                    val subMime = when (sub.file.substringBefore('?').substringAfterLast('.').lowercase()) {
                        "srt" -> MimeTypes.APPLICATION_SUBRIP; "ass", "ssa" -> MimeTypes.TEXT_SSA; else -> MimeTypes.TEXT_VTT
                    }
                    MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(subUrl)).setMimeType(subMime).setLabel(givenName(sub.label))
                        .setSelectionFlags(if (sub.default) C.SELECTION_FLAG_DEFAULT else 0).build()
                }
                val item = StreamDrm.configure(MediaItem.Builder().setUri(url).setMimeType(mime).setSubtitleConfigurations(subtitles), source.drm).build()
                val factory = StreamDrm.configure(DefaultMediaSourceFactory(streamHttp.dataSourceFactory), source.drm)
                val video = factory.createMediaSource(item)
                val audio = source.audioTracks.map { track ->
                    DefaultMediaSourceFactory(streamHttp.dataSourceFactoryFor(track.headers)).createMediaSource(MediaItem.fromUri(track.url))
                }
                player.setMediaSource(if (audio.isEmpty()) video else androidx.media3.exoplayer.source.MergingMediaSource(true, video, *audio.toTypedArray()))
                player.prepare(); applyPlayback()
                status.text = "${room.optJSONObject("content")?.optString("title").orEmpty()} · ${givenName(source.quality)}"
            } catch (c: CancellationException) { throw c }
            catch (e: Exception) {
                if (sourceIndex + 1 < sources.size) { sourceIndex++; prepareSource() }
                else { status.text = humanError(e); showRows() }
            }
        }
    }
    private fun showTracks() {
        androidx.appcompat.app.AlertDialog.Builder(this).setTitle(R.string.party_tracks)
            .setItems(arrayOf(getString(R.string.player_audio_title), getString(R.string.player_subtitle_title), getString(R.string.player_quality_title))) { _, kind ->
                if (kind == 2) {
                    val variants = com.saikou.sozo_tv.domain.player.NativeQualities.of(player.currentTracks)
                    val names = listOf(getString(R.string.quality_auto)) + variants.map { "${it.height}p · ${com.saikou.sozo_tv.domain.player.NativeQualities.bitrateLabel(it.bitrate)}" }
                    androidx.appcompat.app.AlertDialog.Builder(this).setTitle(R.string.player_quality_title).setItems(names.toTypedArray()) { _, choice ->
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                            .apply { variants.getOrNull(choice - 1)?.let { addOverride(com.saikou.sozo_tv.domain.player.NativeQualities.overrideFor(it)) } }.build()
                    }.show()
                } else {
                    val type = if (kind == 0) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
                    val options = if (kind == 0) com.saikou.sozo_tv.domain.player.NativeTracks.audio(player.currentTracks, trackWords())
                        else com.saikou.sozo_tv.domain.player.NativeTracks.text(player.currentTracks, trackWords())
                    val names = listOf(getString(if (kind == 0) R.string.quality_auto else R.string.off)) + options.map { "${it.label} ${it.detail}" }
                    androidx.appcompat.app.AlertDialog.Builder(this).setTitle(if (kind == 0) R.string.player_audio_title else R.string.player_subtitle_title).setItems(names.toTypedArray()) { _, choice ->
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(type)
                            .setTrackTypeDisabled(type, kind == 1 && choice == 0)
                            .apply { options.getOrNull(choice - 1)?.let { addOverride(com.saikou.sozo_tv.domain.player.NativeTracks.overrideFor(it)) } }.build()
                    }.show()
                }
            }.show()
    }
    private fun leaveRoom() {
        client.leave(); generation++; resolveJob?.cancel(); player.stop(); contentKey = ""; room = JSONObject(); sentIncoming = false
        torrentHash?.let { hash -> lifecycleScope.launch { torrent.drop(hash) } }; torrentHash = null
        proxy.stop(); lobby.visibility = View.VISIBLE; roomControls.visibility = View.GONE; roomTitle.setText(R.string.tv_watch_party_title); status.setText(R.string.party_left)
        showRows(); lobby.getChildAt(0)?.requestFocus()
    }
    private suspend fun ensureAllowed(content: JSONObject) {
        val id = content.optString("provider").let { if (it.startsWith("cs:") || it.startsWith("an:") || it.startsWith("sv:")) it else "sv:$it" }
        if (!ExtensionEngine.shared.hasProvider(id)) throw AppFailure(R.string.party_source_missing, "$id is not here for this profile")
    }
    private fun contentFromIntent(): JSONObject? {
        val provider = intent.getStringExtra("provider") ?: return null
        val ref = intent.getStringExtra("mediaRef")?.let {
            ExtensionEngine.shared.sharedReference(if (':' in provider) provider else "sv:$provider", it)
        } ?: return null
        return JSONObject().put("provider", provider.removePrefix("sv:")).put("mediaRef", PartyIdentity.reference(ref, intent.getStringExtra("contentUrl"))).apply {
            listOf("contentUrl", "title", "thumbnail", "type").forEach { key -> intent.getStringExtra(key)?.let { put(key, it) } }
            listOf("episode", "season").forEach { key -> if (intent.hasExtra(key)) put(key, intent.getIntExtra(key, 1)) }
        }
    }
    private fun band() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(36, 20, 36, 20); setBackgroundColor(BAND_COLOR) }
    private fun label(text: String, size: Float) = TextView(this).apply { this.text = text; textSize = size; setTextColor(Color.WHITE); setPadding(8, 8, 8, 8) }
    private fun button(text: String, action: () -> Unit) = Button(this).apply { this.text = text; isAllCaps = false; textSize = 16f; minimumHeight = 60; setPadding(18, 8, 18, 8); setOnClickListener { action() } }
    private fun guarded(block: suspend () -> Unit) { lifecycleScope.launch { try { block() } catch (c: CancellationException) { throw c } catch (e: Exception) { status.text = humanError(e) } } }
    override fun onStop() { stopped = true; if (isHost && player.playWhenReady) client.emit("party:control", JSONObject().put("action", "pause").put("positionSec", player.currentPosition / 1000.0)); player.pause(); super.onStop() }
    override fun onStart() { super.onStart(); stopped = false; if (::player.isInitialized) applyPlayback() }
    override fun onDestroy() { client.leave(); heartbeat?.cancel(); resolveJob?.cancel(); playerView.player = null; player.release(); proxy.stop(); torrentHash?.let { hash -> CoroutineScope(Dispatchers.IO).launch { torrent.drop(hash) } }; super.onDestroy() }

    companion object {
        private const val ROWS_MS = 5_000L
        private const val BAND_COLOR = 0xB3101218.toInt()
        private const val SUBTITLES_ABOVE_ROWS = 0.28f

        /** The volume is the TV's own business. */
        internal fun wakesRows(keyCode: Int): Boolean =
            keyCode != KeyEvent.KEYCODE_VOLUME_UP && keyCode != KeyEvent.KEYCODE_VOLUME_DOWN &&
                keyCode != KeyEvent.KEYCODE_VOLUME_MUTE
    }
}
