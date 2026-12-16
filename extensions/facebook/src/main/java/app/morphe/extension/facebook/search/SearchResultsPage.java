/*
 * Copyright 2026 simpleApp contributors
 */
package app.morphe.extension.facebook.search;

import androidx.annotation.Nullable;

import java.util.List;

import app.morphe.extension.facebook.ads.SearchAdFilter;
import app.morphe.extension.shared.Logger;

/**
 * Shared entry point for Facebook search results page filtering.
 */
@SuppressWarnings("unused")
public final class SearchResultsPage {
    private SearchResultsPage() {
    }

    /**
     * Filters a search results page's module list before Facebook builds the page.
     * Returning {@code null} keeps Facebook's original list unchanged.
     */
    @Nullable
    public static List<Object> keptModules(@Nullable List<?> modules, @Nullable String page) {
        try {
            return SearchAdFilter.keptResults(modules, page);
        } catch (Throwable failure) {
            Logger.printException(() -> "SearchResultsPage: could not filter modules", failure);
            return null;
        }
    }
}
