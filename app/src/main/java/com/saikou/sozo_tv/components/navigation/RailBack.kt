package com.saikou.sozo_tv.components.navigation

import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher

/**
 * Back goes from the page to the rail first; [focusRail] says whether it did. With the rail already
 * focused, or hidden, Back is left to whoever is next in line: the page to pop, else the way out.
 */
class RailBack(
    private val dispatcher: OnBackPressedDispatcher,
    private val focusRail: () -> Boolean,
) : OnBackPressedCallback(true) {
    override fun handleOnBackPressed() {
        if (focusRail()) return
        isEnabled = false
        dispatcher.onBackPressed()
        isEnabled = true
    }
}
