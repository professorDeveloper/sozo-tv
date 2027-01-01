package com.saikou.sozo_tv.presentation.screens.profile

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.data.local.pref.PreferenceManager
import androidx.core.view.isVisible
import com.saikou.sozo_tv.data.remote.anilist.AnilistViewer
import com.saikou.sozo_tv.data.repository.AnilistConnection
import com.saikou.sozo_tv.data.remote.mal.MalConnection
import com.saikou.sozo_tv.data.model.SeasonalTheme
import com.saikou.sozo_tv.databinding.MyAccountPageBinding
import com.saikou.sozo_tv.presentation.viewmodel.SettingsViewModel
import com.saikou.sozo_tv.utils.currentCode
import com.saikou.sozo_tv.utils.gone
import com.saikou.sozo_tv.utils.loadImage
import com.saikou.sozo_tv.utils.visible
import kotlinx.coroutines.launch
import org.koin.androidx.viewmodel.ext.android.activityViewModel
import com.saikou.sozo_tv.components.TvOptionChipView
import androidx.core.os.LocaleListCompat
import androidx.appcompat.app.AppCompatDelegate
import android.widget.LinearLayout
import com.saikou.sozo_tv.engine.network.ExtensionDns

class MyAccountPage : Fragment() {

    private var _binding: MyAccountPageBinding? = null
    private val binding get() = _binding!!

    private lateinit var preferenceManager: PreferenceManager

    private var ignoreNsfwCallback = false
    private var themePreviewAnimator: ValueAnimator? = null

    private var ignoreWinterToggleCallback = false
    private var lastNonWinterTheme: SeasonalTheme = SeasonalTheme.DEFAULT
    private val settingsViewModel: SettingsViewModel by activityViewModel()

    interface AuthNavigator {
        fun openLogin()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = MyAccountPageBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onDestroyView() {
        themePreviewAnimator?.cancel()
        themePreviewAnimator = null
        _binding = null
        super.onDestroyView()
    }

    @SuppressLint("SetTextI18n", "StringFormatMatches")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        preferenceManager = PreferenceManager()
        // Observed rather than read once: linking happens on another screen, and this fragment
        // is not rebuilt when the user comes back from it.
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                settingsViewModel.deviceSession.collect { session ->
                    val signedOut = session == null
                    // Sign-in can land while the guest is standing on this button.
                    // Move the D-pad somewhere real first; Android's own recovery
                    // walks the whole window and lands on the rail.
                    if (!signedOut && binding.loginButton.hasFocus()) {
                        binding.loginButton.focusSearch(View.FOCUS_DOWN)?.requestFocus()
                    }
                    binding.loginButton.visibility =
                        if (signedOut) View.VISIBLE else View.GONE
                    binding.accountDeleteHint.isVisible = !signedOut
                }
            }
        }
        settingsViewModel.profileData.observe(viewLifecycleOwner) {
            val name = it.nameOr(getString(R.string.guest))
            binding.profileNameTextView.text = name
            binding.accountType.text = it.email ?: getString(R.string.guest_account)
            // The placeholder was left at the layout's literal "G", so a signed-in user without an
            // avatar was shown a guest's initial.
            name.trim().firstOrNull()?.let { c ->
                binding.avatarInitials.text = c.uppercase()
            }
            // Only swap the initials placeholder for a real image when there IS one: loadImage()
            // paints the 404 wallpaper on a blank URL, which a guest would otherwise get as both
            // their avatar and their banner.
            if (!it.avatarUrl.isNullOrBlank()) {
                binding.realAvatar.background = null
                binding.avatarInitials.gone()
                binding.avatarImageView.visible()
                binding.avatarImageView.loadImage(it.avatarUrl)
            }
            if (it.bannerImg.isNotBlank()) binding.bannerImageView.loadImage(it.bannerImg)
            binding.unreadCount.text = it.unreadNotificationCount.toString()
        }
        setupLoginButton()
        setupAnilistRow()
        setupMalRow()

        // Counted on this device, so it reflects what is actually here rather
        // than what the account has somewhere else.
        settingsViewModel.accountStats.observe(viewLifecycleOwner) { stats ->
            binding.statWatched.text = stats.watched.toString()
            binding.statSaved.text = stats.saved.toString()
        }
        settingsViewModel.loadStats()

        setupAppearanceSection()
        setupNetworkSection()
        setupStreamingQualitySection()
        setupPlayerEngineSection()
        binding.openDownloads.setOnClickListener {
            startActivity(android.content.Intent(requireContext(), com.saikou.sozo_tv.presentation.activities.DownloadsActivity::class.java))
        }
        binding.openWatchParty.setOnClickListener {
            startActivity(android.content.Intent(requireContext(), com.saikou.sozo_tv.presentation.activities.WatchPartyActivity::class.java))
        }
        wireChoiceFocus(binding.openDownloads.parent as ViewGroup, binding.libraryToolsDropdown)
        setupLanguageSection()
        setupContentControlsSection()
    }

    /**
     * The link is made on the phone, so this screen was the one place a connected account was
     * never visible on the TV at all.
     */
    private fun setupAnilistRow() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                settingsViewModel.refreshAnilist()
                settingsViewModel.anilistConnection.collect { connection ->
                    val viewer = (connection as? AnilistConnection.Connected)?.viewer
                    binding.anilistAccount.text = viewer?.name
                        ?: getString(R.string.anilist_connect_on_phone)
                    val avatar = viewer?.avatarUrl
                    if (!avatar.isNullOrBlank()) binding.anilistAvatar.loadImage(avatar)

                    // What the account actually holds, once the profile has been
                    // fetched. Hidden rather than shown as zeroes while it is on
                    // its way — a row of noughts reads as an empty list, not as
                    // "still loading".
                    binding.anilistStats.isVisible = viewer?.hasStats == true
                    if (viewer?.hasStats == true) {
                        binding.anilistStats.text = anilistStatsLine(viewer)
                    }

                    // The Sozo profile ships no banner, so the header strip has
                    // always been empty. AniList publishes one — when it is
                    // connected, the account finally looks like somebody's.
                    val banner = viewer?.bannerUrl
                    if (!banner.isNullOrBlank()) binding.bannerImageView.loadImage(banner)
                }
            }
        }
    }


    /**
     * The MyAnimeList counterpart of [setupAnilistRow].
     *
     * No stats line: the backend link carries a name and an avatar, and MAL's
     * own statistics would be a second network call for a row nobody navigates
     * to. Who is connected is the whole job here.
     */
    private fun setupMalRow() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                settingsViewModel.refreshMal()
                settingsViewModel.malConnection.collect { connection ->
                    val viewer = (connection as? MalConnection.Connected)?.viewer
                    binding.malAccount.text = viewer?.name
                        ?: getString(R.string.mal_connect_on_phone)
                    val avatar = viewer?.avatarUrl
                    if (!avatar.isNullOrBlank()) binding.malAvatar.loadImage(avatar)
                }
            }
        }
    }

    /** "142 anime · 1,208 episodes · 8.4 avg · 21d watched" — only the parts that exist. */
    private fun anilistStatsLine(viewer: AnilistViewer): String = buildList {
        if (viewer.animeCount > 0) add(getString(R.string.anilist_stat_titles, viewer.animeCount))
        if (viewer.episodesWatched > 0) {
            add(getString(R.string.anilist_stat_episodes, viewer.episodesWatched))
        }
        if (viewer.meanScore > 0.0) {
            add(getString(R.string.anilist_stat_score, viewer.meanScore / 10.0))
        }
        // Minutes are how AniList stores it and days are how people think of it.
        val days = viewer.minutesWatched / 1440
        if (days > 0) add(getString(R.string.anilist_stat_days, days))
    }.joinToString(" · ")

    private fun setupLoginButton() {
        binding.loginButton.setOnClickListener {
            val host = activity
            if (host is AuthNavigator) {
                host.openLogin()
            } else {
                Toast.makeText(requireContext(), getString(R.string.login_not_connected), Toast.LENGTH_SHORT)
                    .show()
            }
        }
    }

    private fun setupAppearanceSection() {
        setupSubtitleStyle(binding, preferenceManager)
        setupThemeDemo(binding)
    }

    /**
     * The in-app language picker.
     *
     * Android 13+ exposes a per-app language in the system settings, and
     * `locales_config.xml` is what fills it — but the device this matters most
     * on is a cheap TV box that shipped in a language its owner did not choose
     * and would not know to change system-wide. So the same list is offered
     * here, where they are already looking.
     *
     * `setApplicationLocales` recreates the activity itself; the AppCompat
     * backport carries that down to API 21, so nothing here is gated on 13.
     */
    private fun setupStreamingQualitySection() {
        val container = binding.streamingQualityChips
        val preferences = requireContext().getSharedPreferences("playback_quality", android.content.Context.MODE_PRIVATE)
        val choices = listOf(
            "auto" to getString(R.string.tv_stream_quality_auto),
            "2160" to "2160p",
            "1080" to "1080p",
            "720" to "720p",
            "480" to "480p",
            "360" to "360p",
            "lowest" to getString(R.string.tv_stream_quality_data_saver),
        )
        container.removeAllViews()
        choices.forEach { (id, label) ->
            container.addView(TvOptionChipView(requireContext()).apply {
                text = label
                tag = id
                isSelected = id == preferences.getString("preferred_resolution", "auto")
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = (12 * resources.displayMetrics.density).toInt() }
                setOnClickListener {
                    preferences.edit().putString("preferred_resolution", id).apply()
                    for (index in 0 until container.childCount) {
                        val chip = container.getChildAt(index)
                        chip.isSelected = chip.tag == id
                    }
                }
            })
        }
        wireChoiceFocus(container, binding.streamingQualityDropdown)
    }

    private fun setupPlayerEngineSection() {
        val container = binding.playerEngineChips
        val preferences = requireContext().getSharedPreferences("playback_quality", android.content.Context.MODE_PRIVATE)
        container.removeAllViews()
        listOf("internal" to getString(R.string.tv_player_internal), "external" to getString(R.string.tv_player_external)).forEach { (id, label) ->
            container.addView(TvOptionChipView(requireContext()).apply {
                text = label; tag = id
                isSelected = id == preferences.getString("player_engine", "internal")
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                    marginEnd = (12 * resources.displayMetrics.density).toInt()
                }
                setOnClickListener {
                    preferences.edit().putString("player_engine", id).apply()
                    for (index in 0 until container.childCount) {
                        container.getChildAt(index).isSelected = container.getChildAt(index).tag == id
                    }
                }
            })
        }
        wireChoiceFocus(container, binding.playerEngineDropdown)
    }

    private fun setupNetworkSection() {
        val container = binding.networkChips
        val choices = listOf(
            "" to getString(R.string.tv_dns_system),
            "cloudflare" to "Cloudflare",
            "google" to "Google",
        )
        container.removeAllViews()
        choices.forEach { (id, label) ->
            container.addView(TvOptionChipView(requireContext()).apply {
                text = label
                tag = id
                isSelected = id == ExtensionDns.current()
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = (12 * resources.displayMetrics.density).toInt() }
                setOnClickListener {
                    val selected = ExtensionDns.set(requireContext(), id)
                    for (index in 0 until container.childCount) {
                        val chip = container.getChildAt(index)
                        chip.isSelected = chip.tag == selected
                    }
                }
            })
        }
        wireChoiceFocus(container, binding.networkDropdown)
    }

    /** Keep RIGHT on a row's last option from jumping to the Login button above the row. */
    private fun wireChoiceFocus(container: ViewGroup, section: View) {
        val choices = (0 until container.childCount).map { container.getChildAt(it) }
        choices.forEach { if (it.id == View.NO_ID) it.id = View.generateViewId() }
        choices.forEachIndexed { index, choice ->
            choice.nextFocusLeftId = choices.getOrNull(index - 1)?.id ?: View.NO_ID
            choice.nextFocusRightId = choices.getOrNull(index + 1)?.id ?: choice.id
        }
        choices.firstOrNull()?.let { first ->
            section.findViewById<View>(R.id.dropdown_header)?.nextFocusDownId = first.id
        }
    }

    private fun setupLanguageSection() {
        val container = binding.languageChips
        container.removeAllViews()

        val current = currentCode(
            AppCompatDelegate.getApplicationLocales()
                .takeIf { !it.isEmpty }?.get(0)?.language
                ?: resources.configuration.locales[0].language
        )

        SUPPORTED_LOCALES.forEach { (tag, nativeName) ->
            val chip = TvOptionChipView(requireContext()).apply {
                text = nativeName
                isSelected = tag == current
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = (12 * resources.displayMetrics.density).toInt() }
                setOnClickListener {
                    if (tag == current) return@setOnClickListener
                    AppCompatDelegate.setApplicationLocales(
                        LocaleListCompat.forLanguageTags(tag)
                    )
                }
            }
            container.addView(chip)
        }
        wireChoiceFocus(container, binding.languageDropdown)
    }

    private fun setupContentControlsSection() {
        binding.contentControlsDropdown.setExpanded(
            preferenceManager.isContentControlsExpanded(), animate = false
        )
        binding.contentControlsDropdown.setOnExpandedChangeListener { expanded ->
            preferenceManager.setContentControlsExpanded(expanded)
        }

        binding.mainHistoryToggleRow.setChecked(preferenceManager.isHistoryEnabled())
        binding.mainHistoryToggleRow.setOnCheckedChangedListener { isChecked ->
            preferenceManager.setHistoryEnabled(isChecked)
        }

        binding.channelToggleRow.setChecked(preferenceManager.isChannelEnabled())
        binding.channelToggleRow.setOnCheckedChangedListener { isChecked ->
            preferenceManager.setChannelEnabled(isChecked)
            updateContentControlsHeader()
        }

        binding.nsfwToggleRow.setChecked(preferenceManager.isNsfwEnabled())
        binding.nsfwToggleRow.setOnCheckedChangedListener { isChecked ->
            if (ignoreNsfwCallback) return@setOnCheckedChangedListener

            if (isChecked && !preferenceManager.isNsfwEnabled()) {
                ignoreNsfwCallback = true
                binding.nsfwToggleRow.setChecked(false)
                ignoreNsfwCallback = false

                showNsfwWarningDialog()
                return@setOnCheckedChangedListener
            }

            preferenceManager.setNsfwEnabled(isChecked)
            updateContentControlsHeader()
        }

        updateContentControlsHeader()
    }

    private fun updateContentControlsHeader() {
        val ch = getString(
            if (preferenceManager.isChannelEnabled()) R.string.status_enabled
            else R.string.status_disabled
        )
        val ns = getString(
            if (preferenceManager.isNsfwEnabled()) R.string.status_enabled
            else R.string.status_disabled
        )

        binding.contentControlsDropdown.setSummary(
            getString(R.string.content_controls_summary, ch, ns)
        )
        // "18+" is an age mark, not a word — the same in every language here.
        binding.contentControlsDropdown.setBadge(
            if (preferenceManager.isNsfwEnabled()) "18+" else null
        )
    }

    private fun showNsfwWarningDialog() {
        val dialog = NsfwAlertDialog()

        dialog.setYesContinueListener {
            ignoreNsfwCallback = true
            binding.nsfwToggleRow.setChecked(true)
            ignoreNsfwCallback = false

            preferenceManager.setNsfwEnabled(true)
            updateContentControlsHeader()

            dialog.dismiss()
        }

        dialog.setOnBackPressedListener {
            ignoreNsfwCallback = true
            binding.nsfwToggleRow.setChecked(false)
            ignoreNsfwCallback = false

            preferenceManager.setNsfwEnabled(false)
            updateContentControlsHeader()

            dialog.dismiss()
        }

        dialog.show(parentFragmentManager, "NsfwWarningDialog")
    }

    private fun setupThemeDemo(
        binding: MyAccountPageBinding, onChanged: (() -> Unit)? = null
    ) {
        fun render(theme: SeasonalTheme) {
            if (theme != SeasonalTheme.WINTER) lastNonWinterTheme = theme


            binding.themeDropdown.setSummary(
                when (theme) {
                    SeasonalTheme.DEFAULT -> getString(R.string.subtitle_font_default)
                    SeasonalTheme.WINTER -> getString(R.string.theme_winter)
                }
            )
            ignoreWinterToggleCallback = true
            binding.winterToggleRow.setChecked(theme == SeasonalTheme.WINTER)
            ignoreWinterToggleCallback = false

            onChanged?.invoke()
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                settingsViewModel.seasonalTheme.collect { theme ->
                    render(theme)
                }
            }
        }

        binding.winterToggleRow.setOnCheckedChangedListener { isChecked ->
            if (ignoreWinterToggleCallback) return@setOnCheckedChangedListener

            if (isChecked) {
                settingsViewModel.setSeasonalTheme(SeasonalTheme.WINTER)
            } else {
                settingsViewModel.setSeasonalTheme(lastNonWinterTheme)
            }
        }

    }


    private fun startTextPulse(tv: TextView, fromColor: Int, toColor: Int) {
        themePreviewAnimator?.cancel()
        themePreviewAnimator = ValueAnimator.ofObject(ArgbEvaluator(), fromColor, toColor).apply {
            duration = 900L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            addUpdateListener { a ->
                val c = a.animatedValue as Int
                tv.setTextColor(c)
            }
            start()
        }
    }

    private fun setupSubtitleStyle(
        binding: MyAccountPageBinding, prefs: PreferenceManager, onChanged: (() -> Unit)? = null
    ) {
        var state = prefs.getSubtitleStyle()
        val preview = binding.subtitlePreviewText

        fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

        fun colorName(color: Int): String {
            val ctx = preview.context
            return when (color) {
                ContextCompat.getColor(ctx, R.color.netflix_white) -> getString(R.string.subtitle_color_white)
                ContextCompat.getColor(ctx, R.color.orange) -> getString(R.string.subtitle_color_orange)
                ContextCompat.getColor(ctx, R.color.netflix_gray) -> getString(R.string.subtitle_color_gray)
                ContextCompat.getColor(ctx, R.color.netflix_green) -> getString(R.string.subtitle_color_green)
                ContextCompat.getColor(ctx, R.color.netflix_red) -> getString(R.string.subtitle_color_red)
                ContextCompat.getColor(ctx, R.color.cta_button_normal) -> getString(R.string.subtitle_color_blue)
                else -> "#%06X".format(0xFFFFFF and color)
            }
        }

        fun fontName(font: PreferenceManager.Font): String = when (font) {
            PreferenceManager.Font.DEFAULT -> getString(R.string.subtitle_font_default)
            PreferenceManager.Font.POPPINS -> "Poppins"
            PreferenceManager.Font.DAYS -> "Days"
            PreferenceManager.Font.MONO -> "Mono"
        }

        fun updateHeaderInfo() {
            val summary = listOfNotNull(
                fontName(state.font), "${state.sizeSp}sp", colorName(state.color),
                getString(R.string.subtitle_background).takeIf { state.background },
                getString(R.string.subtitle_outline).takeIf { state.outline },
            ).joinToString(" • ")

            binding.subtitleStyleDropdown.setSummary(summary)
            binding.subtitleStyleDropdown.setBadge(if (state.isDefault()) null else getString(R.string.subtitle_style_custom))
        }

        fun applyPreview() {
            preview.setTextColor(state.color)
            preview.setTextSize(TypedValue.COMPLEX_UNIT_SP, state.sizeSp.toFloat())

            preview.typeface = when (state.font) {
                PreferenceManager.Font.DEFAULT -> Typeface.SANS_SERIF
                PreferenceManager.Font.POPPINS -> ResourcesCompat.getFont(
                    preview.context, R.font.poppins
                )

                PreferenceManager.Font.DAYS -> ResourcesCompat.getFont(preview.context, R.font.days)
                PreferenceManager.Font.MONO -> Typeface.MONOSPACE
            }

            if (state.background) {
                preview.setBackgroundColor(
                    ContextCompat.getColor(
                        preview.context, R.color.netflix_focus_overlay
                    )
                )
                preview.setPadding(dp(12), dp(6), dp(12), dp(6))
            } else {
                preview.background = null
                preview.setPadding(0, 0, 0, 0)
            }

            if (state.outline) preview.setShadowLayer(6f, 0f, 0f, Color.BLACK)
            else preview.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        }

        fun commit() {
            prefs.saveSubtitleStyle(state)
            applyPreview()
            updateHeaderInfo()
            onChanged?.invoke()
        }

        applyPreview()
        updateHeaderInfo()

        val fonts = mapOf(
            binding.subtitleFontDefault to PreferenceManager.Font.DEFAULT,
            binding.subtitleFontPoppins to PreferenceManager.Font.POPPINS,
            binding.subtitleFontDays to PreferenceManager.Font.DAYS,
            binding.subtitleFontMono to PreferenceManager.Font.MONO
        )

        fonts.forEach { (view, font) ->
            view.isSelected = state.font == font
            view.setOnClickListener {
                fonts.keys.forEach { it.isSelected = false }
                view.isSelected = true
                state = state.copy(font = font)
                commit()
            }
        }

        binding.subtitleSizeStepper.setValue(state.sizeSp)
        binding.subtitleSizeStepper.setOnValueChangedListener {
            state = state.copy(sizeSp = it)
            commit()
        }

        val ctx = preview.context
        val colorMap = mapOf(
            binding.subtitleColorWhite to ContextCompat.getColor(ctx, R.color.netflix_white),
            binding.subtitleColorOrange to ContextCompat.getColor(ctx, R.color.orange),
            binding.subtitleColorGray to ContextCompat.getColor(ctx, R.color.netflix_gray),
            binding.subtitleColorGreen to ContextCompat.getColor(ctx, R.color.netflix_green),
            binding.subtitleColorRed to ContextCompat.getColor(ctx, R.color.netflix_red),
            binding.subtitleColorBlue to ContextCompat.getColor(ctx, R.color.cta_button_normal)
        )
        colorMap.forEach { (v, c) -> v.isSelected = (state.color == c) }

        fun selectColor(view: View, color: Int) {
            colorMap.keys.forEach { it.isSelected = false }
            view.isSelected = true
            state = state.copy(color = color)
            commit()
        }
        colorMap.forEach { (v, c) -> v.setOnClickListener { selectColor(v, c) } }

        binding.subtitleBgOn.isSelected = state.background
        binding.subtitleBgOff.isSelected = !state.background

        binding.subtitleBgOff.setOnClickListener {
            binding.subtitleBgOff.isSelected = true
            binding.subtitleBgOn.isSelected = false
            state = state.copy(background = false)
            commit()
        }
        binding.subtitleBgOn.setOnClickListener {
            binding.subtitleBgOff.isSelected = false
            binding.subtitleBgOn.isSelected = true
            state = state.copy(background = true)
            commit()
        }

        binding.subtitleOutlineOn.isSelected = state.outline
        binding.subtitleOutlineOff.isSelected = !state.outline

        binding.subtitleOutlineOff.setOnClickListener {
            binding.subtitleOutlineOff.isSelected = true
            binding.subtitleOutlineOn.isSelected = false
            state = state.copy(outline = false)
            commit()
        }
        binding.subtitleOutlineOn.setOnClickListener {
            binding.subtitleOutlineOff.isSelected = false
            binding.subtitleOutlineOn.isSelected = true
            state = state.copy(outline = true)
            commit()
        }
    }

    private companion object {
        /**
         * Kept in step with `res/xml/locales_config.xml`.
         *
         * Native names on purpose: someone looking for their own language finds
         * it fastest written the way they write it, which is the whole point on
         * a television that is currently speaking the wrong one.
         */
        val SUPPORTED_LOCALES = listOf(
            "en" to "English",
            "uz" to "O‘zbekcha",
            "ru" to "Русский",
            "de" to "Deutsch",
            "nl" to "Nederlands",
            "es" to "Español",
            "pt" to "Português",
            "fr" to "Français",
            "tr" to "Türkçe",
            "id" to "Bahasa Indonesia",
        )
    }

}
