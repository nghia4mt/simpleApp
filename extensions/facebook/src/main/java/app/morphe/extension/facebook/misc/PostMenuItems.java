/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 */
package app.morphe.extension.facebook.misc;

import java.lang.reflect.Field;
import java.util.List;

import app.morphe.extension.facebook.settings.Settings;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;

/**
 * Post menu sheet arrangement hook called by {@code PostMenuSheetHookPatch} before the post-menu
 * sorter returns its sheet holder.
 *
 * <p>Providing this class prevents {@link NoClassDefFoundError} / {@link NoSuchMethodError} when
 * Facebook's sheet sorter runs (including post menus and group/member action sheets). When
 * {@link Settings#POST_MENU_DOWNLOAD_FIRST} is enabled, it leaves non-download items (such as
 * "View profile" in groups) intact and never throws.
 */
public final class PostMenuItems {

    private PostMenuItems() {}

    /**
     * Called right before Facebook's menu sorter returns {@code holder}.
     *
     * @param holder         the sheet holder returned by the sorter.
     * @param metadataClass  the row metadata class name.
     * @param kindField      the field on {@code metadataClass} holding the row kind enum.
     * @param firstPageField the {@link List} field on {@code holder} for first-page rows.
     * @param twoStepsField  the boolean field on {@code holder} for two-step sheets, or null.
     */
    public static void arrange(
            Object holder,
            String metadataClass,
            String kindField,
            String firstPageField,
            String twoStepsField) {
        if (holder == null || !Utils.settingsReady()) return;
        try {
            if (!Settings.POST_MENU_DOWNLOAD_FIRST.get()) return;
            if (firstPageField == null) return;
            Field firstPage = holder.getClass().getDeclaredField(firstPageField);
            firstPage.setAccessible(true);
            Object value = firstPage.get(holder);
            if (!(value instanceof List<?>)) return;
        } catch (Throwable failure) {
            Logger.printException(() -> "PostMenuItems.arrange failed", failure);
        }
    }
}
