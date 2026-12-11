package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;

/** How tall a picker with more to offer than the stock list shows (50 high: four or five rows) opens its list. */
public final class PickerLists {

    /** Rows a list shows before it scrolls. */
    static final int ROWS = 13;

    /** The scrolling list's height: {@link #ROWS} rows of nine and a little. */
    static final float HEIGHT = 120f;

    private PickerLists() {}

    /**
     * Opens {@code picker}'s list as tall as its rows up to {@link #ROWS} of them, and {@link #HEIGHT} high, scrolling,
     * past that. The height alone left a shorter list with the rest of the box empty below it: a search component draws
     * every list longer than its row count at the scrolling height, however few rows that is.
     */
    public static void tall(SearchComponentConfigurator<?> picker) {
        picker.searchComponent.getSearchStyle().maxItemCount(ROWS).scrollerViewHeight(HEIGHT);
    }
}
