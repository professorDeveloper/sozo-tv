package com.saikou.sozo_tv.presentation.activities

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.view.View
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.text.bold
import androidx.core.text.color
import androidx.core.text.inSpans
import com.bumptech.glide.Glide
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.components.spoiler.SpoilerPlugin
import com.saikou.sozo_tv.databinding.ActivityUpdateBinding
import com.saikou.sozo_tv.domain.model.AppUpdate
import com.saikou.sozo_tv.domain.update.ReleaseNote
import com.saikou.sozo_tv.presentation.viewmodel.UpdateViewModel
import com.saikou.sozo_tv.utils.gone
import com.saikou.sozo_tv.utils.requestInitialFocus
import com.saikou.sozo_tv.utils.snackString
import com.saikou.sozo_tv.utils.visible
import io.noties.markwon.Markwon
import io.noties.markwon.html.HtmlPlugin
import org.koin.androidx.viewmodel.ext.android.viewModel

class UpdateActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_APP_LINK = "extra_app_link"
        private const val EXTRA_APP_IMG = "extra_app_img"
        private const val EXTRA_CHANGE_LOG = "extra_change_log"
        private const val EXTRA_MANDATORY = "extra_mandatory"
        private const val EXTRA_VERSION = "extra_version"

        private const val PV_MIN = 0f
        private const val PV_MAX = 1000f

        private const val NOTE_INDENT_DP = 16

        fun newIntent(context: Context, update: AppUpdate): Intent {
            return Intent(context, UpdateActivity::class.java).apply {
                putExtra(EXTRA_APP_LINK, update.appLink)
                putExtra(EXTRA_APP_IMG, update.imageLink)
                putExtra(EXTRA_CHANGE_LOG, update.changeLog)
                putExtra(EXTRA_MANDATORY, update.isMandatory)
                putExtra(EXTRA_VERSION, update.versionCode)
            }
        }
    }

    private lateinit var binding: ActivityUpdateBinding
    private val vm: UpdateViewModel by viewModel()

    private val appLink: String? by lazy { intent.getStringExtra(EXTRA_APP_LINK) }
    private val appImg: String? by lazy { intent.getStringExtra(EXTRA_APP_IMG) }
    private val changeLog: String? by lazy { intent.getStringExtra(EXTRA_CHANGE_LOG) }
    private val isMandatory: Boolean by lazy { intent.getBooleanExtra(EXTRA_MANDATORY, false) }
    private val version: Long by lazy { intent.getLongExtra(EXTRA_VERSION, 0L) }

    private val askNotif = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        // The page shows the progress itself; the notification is only an extra.
        startDownload()
    }

    private val askUnknownSources = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (canInstallUnknownApps()) {
            vm.installApk(this)
        } else {
            snackString(getString(R.string.update_installs_refused))
        }
    }

    private val askInstall =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                setResult(Activity.RESULT_OK)
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityUpdateBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.progressView1.apply {
            min = PV_MIN
            max = PV_MAX
            progressFromPrevious = true
            autoAnimate = true
        }

        binding.progressView1.gone()
        setProgressUi(0)

        binding.bottomSheerCustomTitle.text = getString(R.string.update_available)
        binding.updateTxt.text = getString(R.string.update_now)
        binding.updateBtn.isEnabled = true
        binding.updateBtn.visible()

        setupDeclinePath()

        showNote(changeLog, appImg)
        // Before the result of the permission screen arrives: Android may have closed the app there.
        vm.resume(this, version)
        observeVm()

        binding.updateBtn.setOnClickListener {
            when (vm.uiState.value) {
                is UpdateViewModel.UiState.DownloadComplete -> {
                    if (!canInstallUnknownApps()) {
                        snackString(getString(R.string.update_allow_installs))
                        openUnknownSourcesSettings()
                    } else {
                        vm.installApk(this)
                    }
                }

                is UpdateViewModel.UiState.Downloading -> {
                }

                is UpdateViewModel.UiState.Waiting -> {
                    // Starting over throws away what is already here, and helps only with a network.
                    if (isOnline()) startDownload() else snackString(getString(R.string.error_no_internet))
                }

                else -> {
                    if (appLink.isNullOrBlank()) {
                        snackString(getString(R.string.update_error_link))
                        return@setOnClickListener
                    }
                    requestNotifPermissionIfNeededAndDownload()
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        vm.cleanup()
    }

    private fun requestNotifPermissionIfNeededAndDownload() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

            if (!granted) {
                askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        startDownload()
    }

    private fun startDownload() {
        val link = appLink ?: return
        binding.progressView1.visible()
        binding.updateBtn.isEnabled = false
        binding.updateTxt.text = getString(R.string.update_downloading)
        vm.startDownload(this, link, version)
    }

    private fun setupDeclinePath() {
        if (isMandatory) return

        binding.laterBtn.visible()
        binding.laterBtn.setOnClickListener { declineUpdate() }

        onBackPressedDispatcher.addCallback(this) { declineUpdate() }
    }

    private fun declineUpdate() {
        setResult(Activity.RESULT_CANCELED)
        finish()
    }

    private fun isOnline(): Boolean =
        (getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager).activeNetwork != null

    private fun canInstallUnknownApps(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            packageManager.canRequestPackageInstalls()
        } else true
    }

    private fun openUnknownSourcesSettings() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:$packageName")
                addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY)
                addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
            }
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY)
                addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
            }
        }

        runCatching { askUnknownSources.launch(intent) }
            .onFailure { snackString(getString(R.string.update_settings_failed)) }
    }

    private fun showNote(text: String?, imageUrl: String?) {
        if (!imageUrl.isNullOrEmpty()) {
            binding.updatePreviewImage.visibility = View.VISIBLE
            Glide.with(this)
                .load(imageUrl)
                .centerCrop()
                .into(binding.updatePreviewImage)
        }

        val note = ReleaseNote.parse(text)
        when {
            note != null -> binding.markdownText.text = styled(note)
            text.isNullOrBlank() -> binding.markdownText.setText(R.string.update_no_notes)
            else -> Markwon.builder(this)
                .usePlugin(HtmlPlugin.create { it.excludeDefaults(true) })
                .usePlugin(SpoilerPlugin())
                .build()
                .setMarkdown(binding.markdownText, text)
        }

        // A stop for the remote only when there is more to read than fits.
        binding.notesScroll.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val long = v.canScrollVertically(1) || v.canScrollVertically(-1)
            if (v.isFocusable != long) v.post { v.isFocusable = long }
        }
    }

    private fun styled(note: ReleaseNote): CharSequence = SpannableStringBuilder().apply {
        val soft = ContextCompat.getColor(this@UpdateActivity, R.color.netflix_text_secondary)
        if (note.tagline.isNotEmpty()) inSpans(RelativeSizeSpan(1.2f)) { append(note.tagline) }
        val indent = (NOTE_INDENT_DP * resources.displayMetrics.density).toInt()
        for (point in note.points) {
            if (isNotEmpty()) append("\n").inSpans(RelativeSizeSpan(0.6f)) { append("\n") }
            inSpans(LeadingMarginSpan.Standard(0, indent)) {
                append("•  ")
                bold { append(point.lead) }
                if (point.lead.isNotEmpty() && point.rest.isNotEmpty()) append(" ")
                color(soft) { append(point.rest) }
            }
        }
    }

    /**
     * progress1000: 0..1000
     * label: 84.4%
     */
    private fun percentText(progress1000: Int): String {
        val p = progress1000.coerceIn(0, 1000) / 10.0
        return String.format("%.1f%%", p)
    }

    /**
     * Skydoves ProgressView to'g'ri ishlashi uchun:
     * - progressView.max = 1000
     * - progressView.progress = 0..1000
     */
    private fun setProgressUi(progress1000: Int) {
        val clamped = progress1000.coerceIn(0, 1000)

        binding.progressView1.progress = clamped.toFloat()
        binding.progressView1.labelText = percentText(clamped)

        if (vm.uiState.value !is UpdateViewModel.UiState.Downloading) return
        binding.bottomSheerCustomTitle.setText(
            if (clamped in 900..999) R.string.update_finishing else R.string.update_downloading
        )
    }

    @SuppressLint("SetTextI18n")
    private fun observeVm() {
        vm.uiState.observe(this) { st ->
            when (st) {
                is UpdateViewModel.UiState.Idle -> {
                    binding.progressView1.gone()
                    binding.bottomSheerCustomTitle.text = getString(R.string.update_available)
                    binding.updateBtn.isEnabled = true
                    binding.updateTxt.text = getString(R.string.update_now)
                    binding.updateBtn.requestInitialFocus()
                    binding.updateBtn.visible()
                }

                is UpdateViewModel.UiState.Downloading -> {
                    binding.progressView1.visible()
                    binding.updateBtn.isEnabled = false
                    binding.updateTxt.text = getString(R.string.update_downloading)
                    setProgressUi(st.progress1000)
                }

                is UpdateViewModel.UiState.Waiting -> {
                    binding.progressView1.visible()
                    binding.bottomSheerCustomTitle.text = getString(R.string.update_waiting)
                    binding.updateBtn.visible()
                    binding.updateBtn.isEnabled = true
                    binding.updateTxt.text = getString(R.string.retry)
                    binding.updateBtn.requestInitialFocus()
                }

                is UpdateViewModel.UiState.DownloadComplete -> {
                    binding.progressView1.gone()
                    binding.bottomSheerCustomTitle.text = getString(R.string.update_download_complete)
                    binding.updateBtn.visible()
                    binding.updateBtn.isEnabled = true
                    binding.updateTxt.text = getString(R.string.update_install_now)
                    binding.updateBtn.requestInitialFocus()

                    if (!st.justNow) return@observe
                    if (!canInstallUnknownApps()) {
                        snackString(getString(R.string.update_allow_installs))
                        openUnknownSourcesSettings()
                    } else {
                        vm.installApk(this)
                    }
                }

                is UpdateViewModel.UiState.DownloadFailed -> {
                    binding.progressView1.gone()
                    binding.bottomSheerCustomTitle.text = getString(R.string.update_download_failed)
                    binding.updateBtn.visible()
                    binding.updateBtn.isEnabled = true
                    binding.updateTxt.text = getString(R.string.update_try_again)
                    binding.updateBtn.requestInitialFocus()
                    snackString(getString(st.words))
                }
            }
        }

        vm.installEvent.observe(this) { ev ->
            when (ev) {
                is UpdateViewModel.InstallEvent.RequestUnknownSources -> {
                    snackString(getString(R.string.update_allow_installs))
                    openUnknownSourcesSettings()
                }

                is UpdateViewModel.InstallEvent.StartInstall -> {
                    runCatching { askInstall.launch(ev.primary) }
                        .onFailure {
                            runCatching { askInstall.launch(ev.fallback) }
                                .onFailure { snackString(getString(R.string.update_error_install)) }
                        }
                }

                is UpdateViewModel.InstallEvent.Error -> snackString(getString(ev.words))
            }
        }
    }
}
