package com.robotkonsol.app.ui;

/**
 * Ekran genişliği, sistem yazı tipi ölçeği ve oyun kolu bağlantı durumuna göre
 * üst çubuktaki öğelerin taşmadan yerleşmesini hesaplayan saf Java yardımcısı.
 */
public final class ResponsiveHeaderLayout {

    public enum Tier {
        COMPACT,
        MEDIUM,
        WIDE
    }

    public static final class Spec {
        public final Tier tier;
        public final boolean showRenameLabel;
        public final boolean useShortRenameLabel;
        public final boolean showGamepadLabel;
        public final boolean showActionBadge;
        public final boolean useShortBluetoothLabel;
        public final boolean useShortStatusLabel;
        public final int horizontalPaddingDp;
        public final int itemGapDp;

        public Spec(
                Tier tier,
                boolean showRenameLabel,
                boolean useShortRenameLabel,
                boolean showGamepadLabel,
                boolean showActionBadge,
                boolean useShortBluetoothLabel,
                boolean useShortStatusLabel,
                int horizontalPaddingDp,
                int itemGapDp
        ) {
            this.tier = tier;
            this.showRenameLabel = showRenameLabel;
            this.useShortRenameLabel = useShortRenameLabel;
            this.showGamepadLabel = showGamepadLabel;
            this.showActionBadge = showActionBadge;
            this.useShortBluetoothLabel = useShortBluetoothLabel;
            this.useShortStatusLabel = useShortStatusLabel;
            this.horizontalPaddingDp = horizontalPaddingDp;
            this.itemGapDp = itemGapDp;
        }
    }

    private ResponsiveHeaderLayout() {
    }

    public static Spec resolve(float availableWidthDp, float fontScale, boolean gamepadConnected) {
        float safeWidth = Float.isFinite(availableWidthDp) ? Math.max(0f, availableWidthDp) : 0f;
        float safeScale = Float.isFinite(fontScale) ? Math.max(1.0f, fontScale) : 1.0f;
        float effectiveWidthDp = safeWidth / safeScale;

        if (effectiveWidthDp >= 860f) {
            return new Spec(
                    Tier.WIDE,
                    true,
                    false,
                    true,
                    true,
                    false,
                    false,
                    12,
                    6
            );
        }

        if (effectiveWidthDp >= 640f) {
            return new Spec(
                    Tier.MEDIUM,
                    true,
                    true,
                    gamepadConnected,
                    effectiveWidthDp >= 750f,
                    true,
                    true,
                    10,
                    6
            );
        }

        return new Spec(
                Tier.COMPACT,
                false,
                true,
                false,
                false,
                true,
                true,
                8,
                5
        );
    }
}
