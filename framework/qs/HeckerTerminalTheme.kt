/* Copyright (C) 2026 Heckeroid OS. SPDX-License-Identifier: Apache-2.0 */
package com.android.systemui.hecker

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Shared Heckeroid Lab terminal palette for native LineageOS 24.0 Quick Settings & Media. */
object HeckerTerminalTheme {
    val CardRadius = 16.dp
    val TileActiveRadius = 14.dp
    val TileInactiveRadius = 16.dp
    val BorderWidth = 1.dp

    @Composable @ReadOnlyComposable
    fun background(): Color = if (isSystemInDarkTheme()) Color(0xFF05090B) else Color(0xFFF1F7F5)

    @Composable @ReadOnlyComposable
    fun card(): Color = if (isSystemInDarkTheme()) Color(0xFF0B1316) else Color(0xFFFFFFFF)

    @Composable @ReadOnlyComposable
    fun border(): Color = if (isSystemInDarkTheme()) Color(0xFF1C3436) else Color(0xFFC3D9D2)

    @Composable @ReadOnlyComposable
    fun foreground(): Color = if (isSystemInDarkTheme()) Color(0xFFE6FFF6) else Color(0xFF0A1A16)

    @Composable @ReadOnlyComposable
    fun secondary(): Color = if (isSystemInDarkTheme()) Color(0xFF8DB1A8) else Color(0xFF46645C)

    @Composable @ReadOnlyComposable
    fun accent(): Color = if (isSystemInDarkTheme()) Color(0xFF3DF5B4) else Color(0xFF00785C)

    @Composable @ReadOnlyComposable
    fun iconBackground(): Color = if (isSystemInDarkTheme()) Color(0xFF0F2B28) else Color(0xFFD3F1E7)

    @Composable @ReadOnlyComposable
    fun button(): Color = if (isSystemInDarkTheme()) Color(0xFF11302B) else Color(0xFFDCF1EA)

    @Composable @ReadOnlyComposable
    fun onAccent(): Color = if (isSystemInDarkTheme()) Color(0xFF02130F) else Color(0xFFFFFFFF)

    @Composable @ReadOnlyComposable
    fun prompt(): Color = if (isSystemInDarkTheme()) Color(0xFFFFB547) else Color(0xFF8F5300)

    @Composable @ReadOnlyComposable
    fun scrim(blurSupported: Boolean): Color = if (isSystemInDarkTheme()) {
        if (blurSupported) Color(0xCC05090B) else Color(0xF505090B)
    } else {
        if (blurSupported) Color(0xCCF1F7F5) else Color(0xF5F1F7F5)
    }

    @Composable @ReadOnlyComposable
    fun mediaArtOverlayCenter(): Color =
        if (isSystemInDarkTheme()) Color(0xBC05090B) else Color(0xD0F1F7F5)

    @Composable @ReadOnlyComposable
    fun mediaArtOverlayEdge(): Color =
        if (isSystemInDarkTheme()) Color(0xE005090B) else Color(0xEBF1F7F5)
}
