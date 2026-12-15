/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 */
package app.morphe.extension.facebook.download;

import android.view.Menu;
import android.view.MenuItem;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import app.morphe.extension.facebook.settings.FamilyNames;
import app.morphe.extension.facebook.settings.Settings;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.diagnostics.HookStatus;

/**
 * Where a post menu's save row goes.
 */
public final class MenuTop {
    private MenuTop() {}

    /** A category no public constant names, which Android's menu sorts before all the others. */
    static final int FIRST_CATEGORY = 0x50000;

    /** How many rows put on top are remembered: a post menu gets three at most. */
    static final int REMEMBERED = 8;

    /** The rows put on top of Facebook's post menu lately, oldest first, held weakly. */
    private static final List<WeakReference<Object>> ROWS = new ArrayList<>();

    static MenuItem add(Menu menu, CharSequence title) {
        return placed(menu, title);
    }

    private static MenuItem placed(Menu menu, CharSequence title) {
        if (!Settings.POST_MENU_DOWNLOAD_FIRST.get()) return menu.add(title);
        if (androids(menu)) return menu.add(Menu.NONE, Menu.NONE, FIRST_CATEGORY, title);
        int lowest = 0;
        for (int i = 0; i < menu.size(); i++) {
            MenuItem row = menu.getItem(i);
            if (row != null) lowest = Math.min(lowest, row.getOrder());
        }
        MenuItem row = menu.add(Menu.NONE, Menu.NONE, lowest == Integer.MIN_VALUE ? lowest : lowest - 1, title);
        remember(row);
        return row;
    }

    /** Keeps [row], so the sheet's hook can tell it from Facebook's rows by the object itself. */
    static void remember(@Nullable Object row) {
        if (row == null) return;
        synchronized (ROWS) {
            for (Iterator<WeakReference<Object>> kept = ROWS.iterator(); kept.hasNext(); ) {
                if (kept.next().get() == null) kept.remove();
            }
            while (ROWS.size() >= REMEMBERED) ROWS.remove(0);
            ROWS.add(new WeakReference<>(row));
        }
    }

    static void forgetForTests() {
        synchronized (ROWS) {
            ROWS.clear();
        }
    }

    /** Whether [item] is a row this put on top of Facebook's post menu. */
    public static boolean isRow(@Nullable Object item) {
        if (item == null) return false;
        synchronized (ROWS) {
            for (WeakReference<Object> kept : ROWS) {
                if (kept.get() == item) return true;
            }
        }
        return false;
    }

    /**
     * Whether the post menu sheet's hook puts the rows on the menu's first page (#603): the switch
     * on, not paused, with a row put on top lately. Never throws.
     */
    public static boolean onFirstPage() {
        try {
            if (!Utils.settingsReady() || !Settings.POST_MENU_DOWNLOAD_FIRST.get()) return false;
            synchronized (ROWS) {
                for (WeakReference<Object> kept : ROWS) {
                    if (kept.get() != null) return true;
                }
            }
            return false;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "post menu Download on the first page", failure);
            return false;
        }
    }

    /** Whether [menu] is one of Android's own, the platform's or AndroidX's, rather than Facebook's. */
    static boolean androids(Menu menu) {
        String name = menu.getClass().getName();
        return name.startsWith("com.android.internal.view.menu.") || name.startsWith("androidx.appcompat.view.menu.")
                || name.startsWith("android.");
    }
}
