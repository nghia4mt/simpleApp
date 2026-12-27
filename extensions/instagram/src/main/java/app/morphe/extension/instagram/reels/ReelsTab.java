package app.morphe.extension.instagram.reels;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.shared.Utils;

/**
 * Runtime hooks for the "Hide the Reels tab" patch.
 * <p>
 * Filters the Reels tab ({@code CLIPS}) out of the bottom navigation tab list and redirects
 * tab switches / initial-tab queries targeting {@code CLIPS} to {@code FEED}.
 */
@SuppressWarnings("unused")
public final class ReelsTab {
    private static final String REELS_TAB_NAME = "CLIPS";
    private static final String HOME_TAB_NAME = "FEED";

    @Nullable
    private static volatile Object cachedHomeTab;

    private ReelsTab() {
    }

    /**
     * Returns true when the Reels bottom navigation tab should be hidden.
     * Defaults to {@code true} before {@link Utils#setContext} completes and fails open on error.
     */
    public static boolean shouldHideReelsTab() {
        if (!Utils.isContextSet()) {
            return true;
        }
        try {
            return Settings.HIDE_REELS_TAB.get();
        } catch (Throwable failure) {
            return false;
        }
    }

    /**
     * Removes the Reels tab from {@code tabs} when hiding is enabled.
     * Always returns a fresh copy when filtering so fixed-size lists never throw.
     */
    @Nullable
    public static List<Object> filterTabs(@Nullable List<Object> tabs) {
        if (tabs == null || tabs.isEmpty() || !shouldHideReelsTab()) {
            return tabs;
        }

        List<Object> filtered = new ArrayList<>(tabs.size());
        for (Object tab : tabs) {
            if (!isReelsTab(tab)) {
                filtered.add(tab);
            }
        }
        return filtered.isEmpty() ? tabs : filtered;
    }

    /**
     * Redirects a {@code CLIPS} tab reference to {@code FEED} when hiding is enabled.
     */
    @Nullable
    public static Object redirectTab(@Nullable Object tab) {
        if (tab == null || !shouldHideReelsTab() || !isReelsTab(tab)) {
            return tab;
        }

        Object homeTab = resolveHomeTab(tab.getClass());
        return homeTab != null ? homeTab : tab;
    }

    private static boolean isReelsTab(@Nullable Object tab) {
        return tab instanceof Enum<?> && REELS_TAB_NAME.equals(((Enum<?>) tab).name());
    }

    @Nullable
    private static Object resolveHomeTab(Class<?> enumClass) {
        Object cached = cachedHomeTab;
        if (cached != null && enumClass.isInstance(cached)) {
            return cached;
        }
        Object[] constants = enumClass.getEnumConstants();
        if (constants == null) {
            return null;
        }
        for (Object constant : constants) {
            if (constant instanceof Enum<?> && HOME_TAB_NAME.equals(((Enum<?>) constant).name())) {
                cachedHomeTab = constant;
                return constant;
            }
        }
        return null;
    }
}
