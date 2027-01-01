package com.saikou.sozo_tv.data.local.pref

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import com.saikou.sozo_tv.app.MyApp
import com.saikou.sozo_tv.data.model.SeasonalTheme
import com.saikou.sozo_tv.domain.player.SubtitleSize
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class PreferenceManager(
    context: Context = MyApp.context,
    private val profileStore: ActiveProfileStore? = runCatching {
        org.koin.core.context.GlobalContext.get().get<ActiveProfileStore>()
    }.getOrNull(),
) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val PREF_NAME = "app_preferences"

        private const val KEY_NSFW_ENABLED = "nsfw_enabled"
        private const val KEY_CHANNEL_ENABLED = "channel_enabled"
        private const val KEY_SKIP_INTRO_ENABLED = "skip_intro_enabled"
        private const val KEY_MODE_ANIME_ENABLED = "mode_anime_enabled"

        private const val KEY_SUBTITLE_CUSTOM = "subtitle_custom"
        private const val KEY_SUBTITLE_FONT = "subtitle_font"
        private const val KEY_SUBTITLE_COLOR = "subtitle_color"
        private const val KEY_SUBTITLE_SIZE = "subtitle_size"
        private const val KEY_SUBTITLE_SCALE = "subtitle_scale"
        private const val KEY_SUBTITLE_BG = "subtitle_bg"
        private const val KEY_SUBTITLE_OUTLINE = "subtitle_outline"

        private const val KEY_APPEARANCE_EXPANDED = "appearance_expanded"
        private const val KEY_CONTENT_CONTROLS_EXPANDED = "content_controls_expanded"

        private const val KEY_AUDIO_LANGUAGE = "audio_language"
        private const val KEY_PLAYBACK_SPEED = "playback_speed"
        private const val KEY_RESIZE_MODE = "player_resize_mode"
        private const val KEY_SUBTITLES_ENABLED = "subtitles_enabled"
        private const val KEY_SUBTITLE_LABEL = "subtitle_label"

        private const val KEY_SEASONAL_THEME = "seasonal_theme"

        private const val KEY_DEMO_THEME_LEGACY = "demo_theme"
    }

    /** Viewer-facing preferences are isolated between household profiles. */
    private fun scoped(key: String): String =
        profileStore?.namespace()?.let { "profile_${it}__$key" } ?: key

    fun isModeAnimeEnabled() = prefs.getBoolean(scoped(KEY_MODE_ANIME_ENABLED), true)
    fun setModeAnime(enabled: Boolean) =
        prefs.edit().putBoolean(scoped(KEY_MODE_ANIME_ENABLED), enabled).apply()

    fun isSkipIntroEnabled() = prefs.getBoolean(scoped(KEY_SKIP_INTRO_ENABLED), false)
    fun setSkipIntroEnabled(enabled: Boolean) =
        prefs.edit().putBoolean(scoped(KEY_SKIP_INTRO_ENABLED), enabled).apply()

    /**
     * The audio language the viewer last chose, as an ISO code — null until they pick one.
     *
     * Persisted because the track objects cannot be: they belong to the stream that declared
     * them, so every new episode rebuilt them from scratch and the choice was silently lost.
     */
    fun getAudioLanguage(): String? = prefs.getString(scoped(KEY_AUDIO_LANGUAGE), null)
    fun setAudioLanguage(code: String?) = prefs.edit().apply {
        val key = scoped(KEY_AUDIO_LANGUAGE)
        if (code.isNullOrBlank()) remove(key) else putString(key, code)
    }.apply()

    fun getPlaybackSpeed(): Float = prefs.getFloat(scoped(KEY_PLAYBACK_SPEED), 1f)
    fun setPlaybackSpeed(speed: Float) = prefs.edit().putFloat(scoped(KEY_PLAYBACK_SPEED), speed).apply()

    fun getResizeModeIndex(): Int = prefs.getInt(scoped(KEY_RESIZE_MODE), 0)
    fun setResizeModeIndex(index: Int) = prefs.edit().putInt(scoped(KEY_RESIZE_MODE), index).apply()

    fun isSubtitlesEnabled(): Boolean = prefs.getBoolean(scoped(KEY_SUBTITLES_ENABLED), true)
    fun setSubtitlesEnabled(enabled: Boolean) =
        prefs.edit().putBoolean(scoped(KEY_SUBTITLES_ENABLED), enabled).apply()

    fun getSubtitleLabel(): String? = prefs.getString(scoped(KEY_SUBTITLE_LABEL), null)
    fun setSubtitleLabel(label: String?) = prefs.edit().apply {
        val key = scoped(KEY_SUBTITLE_LABEL)
        if (label.isNullOrBlank()) remove(key) else putString(key, label)
    }.apply()

    fun isNsfwEnabled() = profileStore?.isKids() != true && prefs.getBoolean(scoped(KEY_NSFW_ENABLED), false)
    fun setNsfwEnabled(enabled: Boolean) =
        prefs.edit().putBoolean(scoped(KEY_NSFW_ENABLED), enabled).apply()

    fun isHistoryEnabled() = prefs.getBoolean(scoped("history_enabled"), true)
    fun setHistoryEnabled(enabled: Boolean) =
        prefs.edit().putBoolean(scoped("history_enabled"), enabled).apply()

    fun isChannelEnabled() = prefs.getBoolean(scoped(KEY_CHANNEL_ENABLED), false)
    fun setChannelEnabled(enabled: Boolean) =
        prefs.edit().putBoolean(scoped(KEY_CHANNEL_ENABLED), enabled).apply()

    // ===== Subtitle Style =====
    data class SubtitleStyle(
        val font: Font = Font.DEFAULT,
        val color: Int = Color.WHITE,
        /** Percent of the player's own size, see [SubtitleSize]. */
        val scale: Int = SubtitleSize.DEFAULT,
        val background: Boolean = false,
        val outline: Boolean = true,
        /**
         * A size saved before it was a percentage. It stays in force until the viewer picks another:
         * the percentage follows the height of the film, so converting it would shrink the text of a
         * wide one.
         */
        val oldSizeSp: Int? = null,
    ) {
        fun isDefault() = this == SubtitleStyle()
    }

    enum class Font { DEFAULT, POPPINS, DAYS, MONO }

    fun getSubtitleStyle(): SubtitleStyle {
        return SubtitleStyle(
            font = runCatching {
                Font.valueOf(prefs.getString(scoped(KEY_SUBTITLE_FONT), Font.DEFAULT.name)!!)
            }.getOrDefault(Font.DEFAULT),
            color = prefs.getInt(scoped(KEY_SUBTITLE_COLOR), Color.WHITE),
            scale = prefs.getInt(scoped(KEY_SUBTITLE_SCALE), SubtitleSize.DEFAULT),
            background = prefs.getBoolean(scoped(KEY_SUBTITLE_BG), false),
            outline = prefs.getBoolean(scoped(KEY_SUBTITLE_OUTLINE), true),
            oldSizeSp = prefs.getInt(scoped(KEY_SUBTITLE_SIZE), 16)
                .takeIf { isSubtitleCustom() && !prefs.contains(scoped(KEY_SUBTITLE_SCALE)) },
        )
    }

    private fun isSubtitleCustom(): Boolean =
        prefs.getBoolean(scoped(KEY_SUBTITLE_CUSTOM), false)

    fun saveSubtitleStyle(style: SubtitleStyle) {
        prefs.edit()
            .putBoolean(scoped(KEY_SUBTITLE_CUSTOM), !style.isDefault())
            .putString(scoped(KEY_SUBTITLE_FONT), style.font.name)
            .putInt(scoped(KEY_SUBTITLE_COLOR), style.color)
            .apply {
                if (style.oldSizeSp != null) putInt(scoped(KEY_SUBTITLE_SIZE), style.oldSizeSp)
                else putInt(scoped(KEY_SUBTITLE_SCALE), style.scale)
            }
            .putBoolean(scoped(KEY_SUBTITLE_BG), style.background)
            .putBoolean(scoped(KEY_SUBTITLE_OUTLINE), style.outline)
            .apply()
    }

    fun getSeasonalTheme(): SeasonalTheme {
        val raw = prefs.getString(KEY_SEASONAL_THEME, null)
        if (!raw.isNullOrBlank()) {
            val parsed = runCatching { SeasonalTheme.valueOf(raw) }
                .getOrDefault(SeasonalTheme.DEFAULT)

            return if (parsed.name.equals("HALLOWEEN", ignoreCase = true)) {
                SeasonalTheme.DEFAULT
            } else parsed
        }

        val legacy = prefs.getString(KEY_DEMO_THEME_LEGACY, null)
        val migrated = when (legacy) {
            "WINTER" -> SeasonalTheme.WINTER
            else -> SeasonalTheme.DEFAULT
        }

        prefs.edit()
            .putString(KEY_SEASONAL_THEME, migrated.name)
            .remove(KEY_DEMO_THEME_LEGACY)
            .apply()

        return migrated
    }

    fun setSeasonalTheme(theme: SeasonalTheme) {
        val safeTheme = if (theme.name.equals("HALLOWEEN", ignoreCase = true)) {
            SeasonalTheme.DEFAULT
        } else theme

        prefs.edit().putString(KEY_SEASONAL_THEME, safeTheme.name).apply()
    }

    fun observeSeasonalTheme(): Flow<SeasonalTheme> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY_SEASONAL_THEME || key == KEY_DEMO_THEME_LEGACY) {
                trySend(getSeasonalTheme())
            }
        }
        trySend(getSeasonalTheme())
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    fun isAppearanceExpanded(): Boolean =
        prefs.getBoolean(scoped(KEY_APPEARANCE_EXPANDED), true)

    fun setAppearanceExpanded(expanded: Boolean) {
        prefs.edit().putBoolean(scoped(KEY_APPEARANCE_EXPANDED), expanded).apply()
    }

    fun isContentControlsExpanded(): Boolean =
        prefs.getBoolean(scoped(KEY_CONTENT_CONTROLS_EXPANDED), false)

    fun setContentControlsExpanded(expanded: Boolean) {
        prefs.edit().putBoolean(scoped(KEY_CONTENT_CONTROLS_EXPANDED), expanded).apply()
    }

    @Deprecated("Theme UI removed. Use getSeasonalTheme()/setSeasonalTheme() or observeSeasonalTheme().")
    enum class DemoTheme { DEFAULT, WINTER, HALLOWEEN }

    @Deprecated("Theme UI removed. Use observeSeasonalTheme().")
    fun observeDemoTheme(): Flow<DemoTheme> =
        observeSeasonalTheme()
            .map { t ->
                when (t.name) {
                    "WINTER" -> DemoTheme.WINTER
                    "HALLOWEEN" -> DemoTheme.DEFAULT
                    else -> DemoTheme.DEFAULT
                }
            }
            .distinctUntilChanged()

    @Deprecated("Theme UI removed. Use getSeasonalTheme().")
    fun getDemoTheme(): DemoTheme =
        when (getSeasonalTheme().name) {
            "WINTER" -> DemoTheme.WINTER
            else -> DemoTheme.DEFAULT
        }

    @Deprecated("Theme UI removed. Use setSeasonalTheme().")
    fun setDemoTheme(theme: DemoTheme) {
        setSeasonalTheme(
            when (theme) {
                DemoTheme.WINTER -> SeasonalTheme.WINTER
                else -> SeasonalTheme.DEFAULT
            }
        )
    }

    fun observeModeAnimeEnabled(): Flow<Boolean> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == scoped(KEY_MODE_ANIME_ENABLED)) trySend(isModeAnimeEnabled())
        }
        trySend(isModeAnimeEnabled())
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    fun putString(source: String, sourceId: String) {
        prefs.edit().putString(source, sourceId).apply()
    }

    fun getString(key: String): String {
        return prefs.getString(key, "") ?: ""
    }
}
