package com.saikou.sozo_tv.presentation.screens.search

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.LayoutInflater
import androidx.activity.OnBackPressedCallback
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.saikou.sozo_tv.utils.humanError
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.adapters.SearchAdapter
import com.saikou.sozo_tv.data.extensions.ExtensionEngine
import com.saikou.sozo_tv.data.extensions.toSearchModel
import com.saikou.sozo_tv.utils.autoFitColumns
import com.saikou.sozo_tv.data.local.pref.PreferenceManager
import com.saikou.sozo_tv.databinding.SearchScreenBinding
import com.saikou.sozo_tv.domain.model.SearchModel
import com.saikou.sozo_tv.presentation.activities.PlayerActivity
import com.saikou.sozo_tv.presentation.viewmodel.SearchViewModel
import com.saikou.sozo_tv.utils.applyFocusedStyle
import com.saikou.sozo_tv.utils.resetStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.androidx.viewmodel.ext.android.viewModel
import java.util.Locale
import androidx.core.content.ContextCompat
import androidx.activity.result.contract.ActivityResultContracts
import android.Manifest

class SearchScreen : Fragment() {
    private var _binding: SearchScreenBinding? = null
    private val binding get() = _binding!!
    private lateinit var searchAdapter: SearchAdapter
    private val model: SearchViewModel by viewModel()
    private var searchJob: Job? = null
    private var lastSearchQuery = ""
    private val preference = PreferenceManager()
    private val VOICE_REQUEST_CODE = 2001

    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false

    /** The search runs on its own while somebody types, so only a pressed Retry may take the focus. */
    private var retried = false
    private var voiceOverlayHideJob: Job? = null

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = SearchScreenBinding.inflate(inflater, container, false)
        return binding.root
    }

    private fun showVoiceOverlay(show: Boolean) {
        voiceOverlayHideJob?.cancel()
        voiceOverlayHideJob = null
        val binding = _binding ?: return
        val overlay = binding.voiceListeningOverlay.root
        overlay.visibility = if (show) View.VISIBLE else View.GONE
        cancelVoiceCallback.isEnabled = show
        if (show) {
            overlay.requestFocus()
        } else if (overlay.hasFocus() || !binding.root.hasFocus()) {
            binding.micBtn.requestFocus()
        }
    }

    private fun hideVoiceOverlayAfter(delayMs: Long) {
        voiceOverlayHideJob?.cancel()
        val expectedBinding = _binding ?: return
        voiceOverlayHideJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(delayMs)
            if (_binding === expectedBinding) showVoiceOverlay(false)
        }
    }

    private val cancelVoiceCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            stopVoiceRecognition()
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, cancelVoiceCallback)
        setupRecyclerView()
        setupCustomKeyboard()
        setupSearchScopeToggle()
        binding.placeHolder.placeHolderBtn.setOnClickListener {
            retried = true
            performSearchImmediate(binding.searchEdt.text.toString())
        }
        initializeSearch()
        observeViewModel()
        setupTVFocusHandling()
        showInitialState()
        preventSystemKeyboard()
        setupSpeechRecognizer()
        binding.searchEdt.requestFocus()
        binding.seasonalBackground.setTheme(PreferenceManager().getSeasonalTheme())
        applyIncomingQuery()
    }

    private fun applyIncomingQuery() {
        val query = arguments?.getString(ARG_QUERY)?.trim().orEmpty()
        if (query.isEmpty()) return
        val searchEverywhere = arguments?.getBoolean(ARG_SEARCH_ALL) ?: false
        arguments?.remove(ARG_QUERY)
        arguments?.remove(ARG_SEARCH_ALL)

        if (searchEverywhere && !searchAllSources) {
            searchAllSources = true
            binding.searchScopeToggle.text = getString(R.string.search_scope_all_sources)
        }

        binding.searchEdt.setText(query)
        binding.searchEdt.setSelection(query.length)
        performSearchImmediate(query)
    }

    private fun setupSpeechRecognizer() {
        val isTV = requireContext().packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

        if (SpeechRecognizer.isRecognitionAvailable(requireContext())) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(requireContext())
            speechRecognizer?.setRecognitionListener(createRecognitionListener(isTV))

            binding.micBtn.setImageResource(R.drawable.ic_mic)
            binding.micBtn.setOnClickListener {
                if (isListening) {
                    stopVoiceRecognition()
                } else {
                    checkAndStartVoiceRecognition()
                }
            }

            binding.micBtn.setOnLongClickListener {
                startAlternativeVoiceSearch()
                true
            }
        } else {
            binding.micBtn.setImageResource(R.drawable.ic_mic)
            binding.micBtn.setOnClickListener {
                startAlternativeVoiceSearch()
            }

            binding.micBtn.setOnLongClickListener {
                startAlternativeVoiceSearch()
                true
            }

            Log.w("SearchScreen", "SpeechRecognizer API not available, using activity intent")
        }
    }

    /**
     * Runs [block] on the UI thread only while there is still a view to touch.
     *
     * The speech recognizer is not lifecycle-aware: its callbacks keep arriving
     * after the user has pressed Back, and both `requireActivity()` and the
     * `binding` getter throw once the fragment is detached. One site was already
     * guarded by hand, which is how this was found — the other five were not.
     */
    private inline fun onUi(crossinline block: () -> Unit) {
        if (!isAdded || _binding == null) return
        activity?.runOnUiThread {
            if (!isAdded || _binding == null) return@runOnUiThread
            block()
        }
    }


    /**
     * What to tell someone whose voice search failed.
     *
     * SpeechRecognizer's own strings name an Android API — "Client side error",
     * "RecognitionService busy" — which is not something a viewer did or can act
     * on. Only the cases they can do something about are worth distinguishing.
     */
    private fun voiceErrorText(error: Int): String = getString(
        when (error) {
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> R.string.voice_error_not_heard
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> R.string.voice_error_permission
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> R.string.error_network
            else -> R.string.voice_error_generic
        }
    )

    private fun createRecognitionListener(isTV: Boolean): RecognitionListener {
        return object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                Log.d("SearchScreen", "Ready for speech")
                isListening = true
                onUi {
                    showVoiceOverlay(true)
                    binding.voiceListeningOverlay.listeningTxt.text = getString(R.string.voice_listening)
                    binding.micBtn.setImageResource(R.drawable.ic_mic)
                }
            }

            override fun onBeginningOfSpeech() {
                Log.d("SearchScreen", "Beginning of speech")
                onUi {
                    binding.voiceListeningOverlay.listeningTxt.text = getString(R.string.voice_listening_speak)
                }
            }

            override fun onRmsChanged(rmsdB: Float) {
            }

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                Log.d("SearchScreen", "End of speech")
                isListening = false
                onUi {
                    binding.micBtn.setImageResource(R.drawable.ic_mic)
                }
            }

            override fun onError(error: Int) {
                isListening = false
                val errorMessage = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                    SpeechRecognizer.ERROR_CLIENT -> "Client side error"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Insufficient permissions"
                    SpeechRecognizer.ERROR_NETWORK -> "Network error"
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network timeout"
                    SpeechRecognizer.ERROR_NO_MATCH -> "No match found"
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "RecognitionService busy"
                    SpeechRecognizer.ERROR_SERVER -> "Server error"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech input"
                    else -> "Unknown error"
                }

                Log.e("SearchScreen", "Speech recognition error: $errorMessage")

                onUi {
                    showVoiceOverlay(false)
                    binding.micBtn.setImageResource(R.drawable.ic_mic)

                    if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        if (isTV) {
                            binding.voiceListeningOverlay.listeningTxt.text =
                                getString(R.string.voice_error_permission)
                            showVoiceOverlay(true)
                            hideVoiceOverlayAfter(2000)
                        } else {
                            startAlternativeVoiceSearch()
                        }
                    } else if (error != SpeechRecognizer.ERROR_NO_MATCH &&
                        error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    ) {
                        binding.voiceListeningOverlay.listeningTxt.text = voiceErrorText(error)
                        showVoiceOverlay(true)
                        hideVoiceOverlayAfter(2000)
                    } else {
                        showVoiceOverlay(false)
                    }
                }
            }

            override fun onResults(results: Bundle?) {
                isListening = false
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val spokenText = matches?.firstOrNull() ?: ""

                Log.d("SearchScreen", "Speech results: $spokenText")

                onUi {
                    showVoiceOverlay(false)
                    binding.micBtn.setImageResource(R.drawable.ic_mic)

                    if (spokenText.isNotEmpty()) {
                        binding.searchEdt.setText(spokenText)
                        binding.searchEdt.setSelection(spokenText.length)
                        performSearchImmediate(spokenText)

                        binding.voiceListeningOverlay.listeningTxt.text =
                            getString(R.string.voice_searching_for, spokenText)
                        showVoiceOverlay(true)
                        hideVoiceOverlayAfter(1500)
                    } else {
                        binding.voiceListeningOverlay.listeningTxt.text = getString(R.string.voice_no_speech)
                        showVoiceOverlay(true)
                        hideVoiceOverlayAfter(1000)
                    }
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: return
                onUi {
                    binding.voiceListeningOverlay.listeningTxt.text = partial
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {
            }
        }
    }

    private fun checkAndStartVoiceRecognition() {
        if (hasMicPermission()) {
            startVoiceRecognition()
            return
        }
        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            requireContext(), Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED

    private val micPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (_binding == null || !isAdded) return@registerForActivityResult
            if (granted) {
                startVoiceRecognition()
            } else {
                startAlternativeVoiceSearch()
            }
        }

    private fun startVoiceRecognition() {
        try {
            val isTV =
                requireContext().packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE,
                    Locale.getDefault().toLanguageTag(),
                )
                putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.voice_prompt))
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)

                if (isTV) {
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 2000)
                    putExtra(
                        RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                        1500
                    )
                }
            }

            showVoiceOverlay(true)
            binding.voiceListeningOverlay.listeningTxt.text = getString(R.string.voice_starting)
            speechRecognizer?.startListening(intent)

        } catch (e: Exception) {
            Log.e("SearchScreen", "Failed to start speech recognition: ${e.message}")
            binding.micBtn.setImageResource(R.drawable.ic_mic)
            showVoiceOverlay(false)

            startAlternativeVoiceSearch()
        }
    }

    private fun startAlternativeVoiceSearch() {
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.voice_prompt))
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }

            if (intent.resolveActivity(requireContext().packageManager) != null) {
                showVoiceOverlay(true)
                binding.voiceListeningOverlay.listeningTxt.text = getString(R.string.voice_starting_search)
                startActivityForResult(intent, VOICE_REQUEST_CODE)
            } else {
                Log.e("SearchScreen", "No speech recognition activity found")
                binding.voiceListeningOverlay.listeningTxt.text = getString(R.string.voice_unavailable)
                showVoiceOverlay(true)
                hideVoiceOverlayAfter(2000)
            }
        } catch (e: Exception) {
            Log.e("SearchScreen", "Alternative voice search error: ${e.message}")
            binding.voiceListeningOverlay.listeningTxt.text = getString(R.string.voice_error)
            showVoiceOverlay(true)
            hideVoiceOverlayAfter(2000)
        }
    }

    private fun stopVoiceRecognition() {
        speechRecognizer?.stopListening()
        speechRecognizer?.cancel()
        isListening = false
        showVoiceOverlay(false)
        binding.micBtn.setImageResource(R.drawable.ic_mic)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (_binding == null) return

        if (requestCode == VOICE_REQUEST_CODE) {
            showVoiceOverlay(false)

            if (resultCode == Activity.RESULT_OK) {
                val results = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                val spokenText = results?.firstOrNull() ?: ""

                if (spokenText.isNotEmpty()) {
                    binding.searchEdt.setText(spokenText)
                    binding.searchEdt.setSelection(spokenText.length)
                    performSearchImmediate(spokenText)
                    binding.voiceListeningOverlay.listeningTxt.text = getString(R.string.voice_searching_for, spokenText)
                    showVoiceOverlay(true)
                    hideVoiceOverlayAfter(1500)
                }
            } else {
                binding.micBtn.setImageResource(R.drawable.ic_mic)
                if (resultCode == Activity.RESULT_CANCELED) {
                    binding.voiceListeningOverlay.listeningTxt.text = getString(R.string.voice_cancelled)
                    showVoiceOverlay(true)
                    hideVoiceOverlayAfter(1500)
                }
            }
        }
    }

    private fun setupTVFocusHandling() {
        binding.vgvSearch.isFocusable = true
        binding.vgvSearch.isFocusableInTouchMode = false
    }

    private fun showInitialState() {
        if (binding.searchEdt.text.toString().trim().isEmpty()) {
            clearSearchResults()
            binding.recommendationsTitle.text = getString(R.string.your_search_recommendations)
            binding.recommendationsTitle.visibility = View.VISIBLE
        }
    }

    private fun hideResultsGrid() {
        // Move focus back to the search field before hiding the grid; setting a currently-focused
        // view GONE strands D-pad focus and Android teleports it to an arbitrary first focusable.
        if (binding.vgvSearch.hasFocus()) binding.searchEdt.requestFocus()
        binding.vgvSearch.visibility = View.GONE
    }

    private fun clearSearchResults() {
        hideResultsGrid()
        binding.placeHolder.root.visibility = View.GONE
        searchAdapter.updateData(emptyList())
    }

    private fun observeViewModel() {
        model.searchResults.observe(viewLifecycleOwner) { movies ->
            searchAdapter.updateData(movies)
            showSearch()
        }
        model.errorData.observe(viewLifecycleOwner) { showSearch() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { model.loading.collect { showSearch() } }
                model.searchProgress.collect {
                    if (searchAllSources && binding.recommendationsTitle.isVisible) {
                        binding.recommendationsTitle.text =
                            resultsHeading(model.searchResults.value?.size ?: 0)
                    }
                }
            }
        }
    }

    private fun showSearch() {
        if (!model.asked) return
        val found = model.searchResults.value?.size ?: 0
        val error = model.errorData.value
        val face = SearchFace.of(found, model.loading.value, error != null)
        val placeHolder = binding.placeHolder

        if (face == SearchFace.RESULTS) binding.vgvSearch.visibility = View.VISIBLE else hideResultsGrid()
        if (face == SearchFace.RESULTS || face == SearchFace.RUNNING) {
            if (placeHolder.placeHolderBtn.hasFocus()) binding.searchEdt.requestFocus()
            placeHolder.root.visibility = View.GONE
            binding.recommendationsTitle.visibility = View.VISIBLE
            binding.recommendationsTitle.text = resultsHeading(found)
            if (face == SearchFace.RESULTS) retried = false
            return
        }

        val failed = face == SearchFace.FAILED
        placeHolder.placeholderTxt.text =
            if (failed) requireContext().humanError(error) else getString(R.string.empty_no_results)
        placeHolder.placeHolderImg.setImageResource(
            if (failed) R.drawable.ic_network_error else R.drawable.ic_place_holder_search
        )
        placeHolder.placeHolderBtn.isVisible = failed
        placeHolder.customButton.text = getString(R.string.retry)
        placeHolder.root.visibility = View.VISIBLE
        if (failed && retried) placeHolder.placeHolderBtn.requestFocus()
        retried = false
    }

    private fun resultsHeading(count: Int): String {
        val query = binding.searchEdt.text.toString().trim()
        if (!searchAllSources) return getString(R.string.search_results_for, query)

        val progress = model.searchProgress.value
        // One line, because the header is a single ellipsized row: the old
        // phrasing wrapped and then truncated mid-word.
        return if (model.loading.value) {
            getString(R.string.search_heading_running, query, count, progress.answered)
        } else {
            getString(
                R.string.search_heading_done,
                query, count, progress.sourcesWithResults, progress.answered,
            )
        }
    }

    private fun setupRecyclerView() {
        searchAdapter = SearchAdapter()
        searchAdapter.setOnItemClickListener { searchModel ->
            Log.d("SearchScreen", "Item clicked: ${searchModel.title}")
            openOnSelectedProvider(searchModel)
        }
        binding.vgvSearch.adapter = searchAdapter
        // 140dp poster + 6dp margin each side. The layout's fixed 4 needed 608dp
        // and the column is ~470dp on a 720p panel, so the last one was clipped.
        binding.vgvSearch.autoFitColumns(itemWidthDp = 125, min = 3, max = 6)
    }

    /**
     * A result without a provider-registry id is resolved against the currently selected source:
     * search the provider by title, take the best match's stable id, then open the existing
     * detail/player flow with it.
     */
    private fun openOnSelectedProvider(searchModel: SearchModel) {
        // A provider result already has a registry id — open it directly.
        searchModel.id?.let { regId ->
            launchPlayer(regId, searchModel.averageScore == 1)
            return
        }
        val title = searchModel.title?.trim().orEmpty()
        if (title.isEmpty()) return

        Toast.makeText(requireContext(), getString(R.string.opening_title, title), Toast.LENGTH_SHORT).show()
        viewLifecycleOwner.lifecycleScope.launch {
            val regId = withContext(Dispatchers.IO) {
                try {
                    ExtensionEngine.shared.search(null, title)
                        ?.items?.firstOrNull()?.toSearchModel()?.id
                } catch (e: Exception) {
                    Log.e("SearchScreen", "provider bridge failed: ${e.message}")
                    null
                }
            }
            if (!isAdded) return@launch
            if (regId != null && regId != -1) {
                launchPlayer(regId, false)
            } else {
                Toast.makeText(
                    requireContext(),
                    getString(R.string.search_not_on_source, title),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    private fun launchPlayer(registryId: Int, isMovie: Boolean) {
        val intent = Intent(requireActivity(), PlayerActivity::class.java)
        intent.putExtra("model", registryId)
        intent.putExtra("isMovie", isMovie)
        requireActivity().startActivity(intent)
    }

    /** false = active source only (default), true = every installed source. */
    private var searchAllSources = false

    private fun setupSearchScopeToggle() {
        binding.searchScopeToggle.setOnClickListener {
            searchAllSources = !searchAllSources
            binding.searchScopeToggle.setText(
                if (searchAllSources) R.string.search_scope_all_sources else R.string.this_source
            )
            // Re-run the text already on screen so flipping the scope shows its
            // effect immediately instead of waiting for the next keystroke.
            val current = lastSearchQuery.ifEmpty { binding.searchEdt.text?.toString().orEmpty() }
            if (current.trim().length >= 2) performSearchImmediate(current)
        }
    }

    private fun performSearchImmediate(query: String) {
        if (query.isNotEmpty()) {
            val q = query.trim()
            // Active provider by default; "All sources" fans out across every
            // installed one (bounded + failure-tolerant in ExtensionEngine).
            searchAdapter.showSource = searchAllSources
            if (searchAllSources) model.searchAllSources(q) else model.searchAnime(q)
            searchAdapter.setQueryText(q)
            binding.recommendationsTitle.visibility = View.VISIBLE
            binding.recommendationsTitle.text = if (searchAllSources) {
                getString(R.string.search_heading_started, query)
            } else {
                getString(R.string.search_results_for, query)
            }
        }
    }

    private fun scheduleSearch(query: String) {
        searchJob?.cancel()

        if (query != lastSearchQuery && query.length >= 2) {
            searchJob = lifecycleScope.launch {
                delay(800)
                performSearchImmediate(query)
                lastSearchQuery = query
            }
        }
    }

    private fun cancelPendingSearch() {
        searchJob?.cancel()
        searchJob = null
        lastSearchQuery = ""
    }

    private fun initializeSearch() {
        binding.searchEdt.apply {
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int
                ) {
                }

                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    val query = s.toString().trim()
                    if (query.isEmpty()) {
                        cancelPendingSearch()
                        model.clear()
                        showInitialState()
                    }
                }

                override fun afterTextChanged(s: Editable?) {}
            })

            setOnEditorActionListener { _, actionId, _ ->
                if (actionId in listOf(
                        EditorInfo.IME_ACTION_GO,
                        EditorInfo.IME_ACTION_SEARCH,
                        EditorInfo.IME_ACTION_SEND,
                        EditorInfo.IME_ACTION_NEXT,
                        EditorInfo.IME_ACTION_DONE
                    )
                ) {
                    val query = text.toString()
                    performSearchImmediate(query)
                    true
                } else {
                    false
                }
            }
        }
    }

    private fun preventSystemKeyboard() {
        binding.searchEdt.apply {
            showSoftInputOnFocus = false
            setOnFocusChangeListener { view, hasFocus ->
                if (hasFocus) {
                    val imm =
                        requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                    imm.hideSoftInputFromWindow(view.windowToken, 0)
                    view.applyFocusedStyle()
                } else {
                    view.resetStyle()
                }
            }
            setOnClickListener {
                val imm =
                    requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.hideSoftInputFromWindow(it.windowToken, 0)
                it.requestFocus()
            }
        }
    }

    private fun setupCustomKeyboard() {
        binding.customKeyboard.setOnKeyClickListener { key ->
            val currentText = binding.searchEdt.text.toString()
            val cursorPosition = binding.searchEdt.selectionStart
            val newText = StringBuilder(currentText).insert(cursorPosition, key).toString()
            binding.searchEdt.setText(newText)
            binding.searchEdt.setSelection(cursorPosition + 1)
            if (newText.trim().isNotEmpty()) {
                scheduleSearch(newText.trim())
            }
        }

        binding.customKeyboard.setOnBackspaceClickListener {
            val currentText = binding.searchEdt.text.toString()
            val cursorPosition = binding.searchEdt.selectionStart
            if (cursorPosition > 0) {
                val newText = StringBuilder(currentText).deleteCharAt(cursorPosition - 1).toString()
                binding.searchEdt.setText(newText)
                binding.searchEdt.setSelection(cursorPosition - 1)
                if (newText.trim().isEmpty()) {
                    cancelPendingSearch()
                    showInitialState()
                } else {
                    scheduleSearch(newText.trim())
                }
            }
        }

        binding.customKeyboard.setOnClearClickListener {
            binding.searchEdt.setText("")
            binding.searchEdt.setSelection(0)
            cancelPendingSearch()
            showInitialState()
        }
    }

    override fun onPause() {
        super.onPause()
        stopVoiceRecognition()
    }

    override fun onDestroyView() {
        voiceOverlayHideJob?.cancel()
        voiceOverlayHideJob = null
        super.onDestroyView()
        stopVoiceRecognition()
        speechRecognizer?.destroy()
        speechRecognizer = null
        cancelPendingSearch()
        _binding = null
    }

    companion object {
        const val ARG_QUERY = "query"

        const val ARG_SEARCH_ALL = "searchAll"
    }

}