/* Copyright (C) 2026 Heckeroid OS; SPDX-License-Identifier: Apache-2.0 */
package com.android.systemui.hecker

import androidx.compose.runtime.*
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.systemui.scene.shared.model.Scenes

/** Shared visibility tracking for the Motion Island media dialog; a fresh playback event restores a dismissed card. */
object HeckerMediaVisibility {
    private var user by mutableIntStateOf(-1)
    private var hidden by mutableStateOf(false)
    private var token: android.media.session.MediaSession.Token? = null
    private var updated = 0L
    private var identity: String? = null
    private var stopped = false
    fun observe(snapshot: HeckerQsMedia.Snapshot?) {
        val current = android.app.ActivityManager.getCurrentUser()
        if (user != current) { user = current; hidden = false; token = null; stopped = false }
        if (!hidden || snapshot == null) return
        if (!snapshot.playing) stopped = true
        if (snapshot.playing && (stopped || snapshot.token != token || snapshot.updated > updated || snapshot.identity != identity)) hidden = false
    }
    fun dismiss(snapshot: HeckerQsMedia.Snapshot?) {
        user = android.app.ActivityManager.getCurrentUser(); token = snapshot?.token
        identity = snapshot?.identity; updated = snapshot?.updated ?: 0L; stopped = snapshot?.playing != true; hidden = true
    }
    fun isHidden(): Boolean = hidden && user == android.app.ActivityManager.getCurrentUser()
}

/** Legacy QS closes outside its inner QQS/QS scene. Follow its native panel callbacks as well. */
object HeckerQsPanelState {
    private var legacy by mutableStateOf(false)
    private var shown by mutableStateOf(false)
    private var nativeExpansion by mutableFloatStateOf(0f)
    private var outerKnown by mutableStateOf(false)
    private var actualPanelFraction by mutableFloatStateOf(0f)
    private var host = java.lang.ref.WeakReference<android.view.View>(null)
    @JvmStatic fun attachHost(view: android.view.View?) {
        host = java.lang.ref.WeakReference(view)
        updateHost()
    }
    @JvmStatic fun setOuterExpansion(fraction: Float) {
        outerKnown = true
        actualPanelFraction = fraction
        updateHost()
    }
    private fun updateHost() {
        // RenderNode alpha updates even if a scene reuses a recorded layer and
        // does not call dispatchDraw while its transition is settling.
        host.get()?.alpha = if (!outerKnown || actualPanelFraction.isFinite() && actualPanelFraction > 0f) 1f else 0f
    }
    @JvmStatic fun setVisible(visible: Boolean) { legacy = true; shown = visible }
    @JvmStatic fun setExpansion(fraction: Float) { legacy = true; nativeExpansion = fraction }
    fun alpha(scope: ContentScope?): Float {
        val state = scope?.layoutState?.transitionState
        val transition = state as? TransitionState.Transition
        val expansion = if (outerKnown) actualPanelFraction else nativeExpansion
        return MediaCardGeometry.shadeAlpha(legacy, shown, expansion,
            state is TransitionState.Idle && state.currentScene == Scenes.Gone,
            transition?.toContent == Scenes.Gone, transition?.fromContent == Scenes.Gone,
            transition?.progress ?: 0f)
    }
}
