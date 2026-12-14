package com.robotkonsol.app.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ResponsiveHeaderLayoutTest {

    @Test
    public void wideScreensShowAllFullLabels() {
        ResponsiveHeaderLayout.Spec spec = ResponsiveHeaderLayout.resolve(900f, 1.0f, false);
        assertEquals(ResponsiveHeaderLayout.Tier.WIDE, spec.tier);
        assertTrue(spec.showRenameLabel);
        assertFalse(spec.useShortRenameLabel);
        assertTrue(spec.showGamepadLabel);
        assertTrue(spec.showActionBadge);
        assertFalse(spec.useShortBluetoothLabel);
        assertFalse(spec.useShortStatusLabel);
    }

    @Test
    public void mediumScreensUseShortLabelsAndConditionalBadges() {
        ResponsiveHeaderLayout.Spec midIdle = ResponsiveHeaderLayout.resolve(700f, 1.0f, false);
        assertEquals(ResponsiveHeaderLayout.Tier.MEDIUM, midIdle.tier);
        assertTrue(midIdle.showRenameLabel);
        assertTrue(midIdle.useShortRenameLabel);
        assertFalse(midIdle.showGamepadLabel);
        assertFalse(midIdle.showActionBadge);
        assertTrue(midIdle.useShortBluetoothLabel);
        assertTrue(midIdle.useShortStatusLabel);

        ResponsiveHeaderLayout.Spec midConnected = ResponsiveHeaderLayout.resolve(780f, 1.0f, true);
        assertEquals(ResponsiveHeaderLayout.Tier.MEDIUM, midConnected.tier);
        assertTrue(midConnected.showGamepadLabel);
        assertTrue(midConnected.showActionBadge);
    }

    @Test
    public void compactScreensAndLargeFontScaleHideSecondaryLabels() {
        ResponsiveHeaderLayout.Spec compact = ResponsiveHeaderLayout.resolve(600f, 1.0f, true);
        assertEquals(ResponsiveHeaderLayout.Tier.COMPACT, compact.tier);
        assertFalse(compact.showRenameLabel);
        assertFalse(compact.showGamepadLabel);
        assertFalse(compact.showActionBadge);
        assertTrue(compact.useShortBluetoothLabel);

        // 720dp genişlikte %130 sistem yazı tipi ölçeği etkin genişliği 553dp'ye düşürür -> COMPACT
        ResponsiveHeaderLayout.Spec scaledCompact = ResponsiveHeaderLayout.resolve(720f, 1.3f, true);
        assertEquals(ResponsiveHeaderLayout.Tier.COMPACT, scaledCompact.tier);
        assertFalse(scaledCompact.showRenameLabel);
        assertFalse(scaledCompact.showActionBadge);
    }
}
