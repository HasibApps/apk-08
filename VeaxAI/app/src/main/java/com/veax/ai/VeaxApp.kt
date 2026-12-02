package com.veax.ai

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate

class VeaxApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Phase 1 ships the dark premium theme only.
        // Light / System Default theme switching is added with the Settings screen (Phase 8).
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
    }
}
