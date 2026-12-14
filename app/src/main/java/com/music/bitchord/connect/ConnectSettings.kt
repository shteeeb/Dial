package com.music.bitchord.connect

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The Dial Connect switches. Their own preference file (`dial_connect`), which
 * is not part of the synced settings: they belong to this device only, so no
 * entry in SyncPolicy is needed. The file is also left out of Android's backup.
 */
object ConnectSettings {
    private var prefs: SharedPreferences? = null

    private val _enabled = MutableStateFlow(false)

    /** The main switch. Off by default in the first builds. */
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _showOthers = MutableStateFlow(true)

    /** "Show Music From Other Devices": attach by itself when another device plays. */
    val showOthers: StateFlow<Boolean> = _showOthers.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        _enabled.value = p.getBoolean(KEY_ENABLED, false)
        _showOthers.value = p.getBoolean(KEY_SHOW_OTHERS, true)
    }

    fun setEnabled(value: Boolean) {
        _enabled.value = value
        prefs?.edit()?.putBoolean(KEY_ENABLED, value)?.apply()
    }

    fun setShowOthers(value: Boolean) {
        _showOthers.value = value
        prefs?.edit()?.putBoolean(KEY_SHOW_OTHERS, value)?.apply()
    }

    const val PREFS = "dial_connect"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_SHOW_OTHERS = "show_others"
}
