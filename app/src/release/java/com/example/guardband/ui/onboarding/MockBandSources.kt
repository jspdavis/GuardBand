package com.example.guardband.ui.onboarding

import android.content.Context

/**
 * Release build: there is no mock band. The debug copy of this object
 * (`app/src/debug`) returns the Mock Sender's band; this one returns null, so
 * the pair step never offers "Use this phone's mock band", "Reset mock band"
 * or the Mock Sender link, and no release build contains the Mock Sender or
 * a way to reach it.
 */
object MockBandSources {

    @Suppress("UNUSED_PARAMETER")
    fun create(context: Context): MockBandSource? = null
}
