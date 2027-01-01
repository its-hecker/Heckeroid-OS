// SPDX-License-Identifier: Apache-2.0
package org.hecker.suite;

/** Window limits in dp. Sized to fit the docked quick-start side rail and reworked music card. */
final class GamingPanelLayout {
    static final int RAIL_WIDTH_DP = 56;
    final int width, height;
    private GamingPanelLayout(int width, int height) { this.width = width; this.height = height; }

    static GamingPanelLayout fit(int safeWidth, int safeHeight) {
        int availableWidth = Math.max(1, safeWidth - 16);
        int availableHeight = Math.max(1, safeHeight - 8);
        boolean landscape = safeWidth > safeHeight;
        int defaultWidth = landscape ? Math.min(392, Math.round(safeWidth * 0.48f)) : 376;
        int defaultHeight = landscape ? Math.min(460, Math.round(safeHeight * 0.90f)) : 648;
        return new GamingPanelLayout(
                Math.min(defaultWidth, availableWidth),
                Math.min(defaultHeight, availableHeight));
    }

    static GamingPanelLayout resize(int safeWidth, int safeHeight, int width, int height) {
        int maxWidth = Math.max(1, safeWidth - 16), maxHeight = Math.max(1, safeHeight - 8);
        // A saved former full-height selection follows the expanded safe-area limit.
        if (height >= safeHeight - 20 && height <= maxHeight) height = maxHeight;
        GamingPanelLayout initial = fit(safeWidth, safeHeight);
        int minWidth = Math.min(286, maxWidth);
        int minHeight = Math.min(300, maxHeight);
        return new GamingPanelLayout(
                Math.max(minWidth, Math.min(maxWidth, width > 0 ? width : initial.width)),
                Math.max(minHeight, Math.min(maxHeight, height > 0 ? height : initial.height)));
    }
}
