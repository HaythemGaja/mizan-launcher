package com.mizan.launcher.core;

import java.util.List;

/** Spatial focus order shared by the TV sidebar and the narrow category strip. */
public final class SettingsDpad {
    private SettingsDpad() { }

    public enum Direction { UP, DOWN, LEFT, RIGHT }

    public static <T> T target(Direction key, boolean stacked, T current, T search,
                               List<? extends T> categories, T selectedCategory,
                               List<? extends T> controls, T rememberedControl) {
        if (current == null || categories.isEmpty()) return null;
        if (current.equals(search)) {
            return key == Direction.DOWN ? selectedCategory : current;
        }
        int index = categories.indexOf(current);
        if (index >= 0) {
            if (stacked && key == Direction.UP) return search;
            if (key == (stacked ? Direction.DOWN : Direction.RIGHT)) {
                return rememberedControl != null ? rememberedControl : current;
            }
            if (key == (stacked ? Direction.LEFT : Direction.UP)) {
                if (index > 0) return categories.get(index - 1);
                return stacked ? current : search;
            }
            if (key == (stacked ? Direction.RIGHT : Direction.DOWN) && index + 1 < categories.size()) {
                return categories.get(index + 1);
            }
            return current;
        }
        index = controls.indexOf(current);
        if (index < 0) return null;
        if (!stacked && key == Direction.LEFT) return selectedCategory;
        if (key == Direction.UP) {
            if (index > 0) return controls.get(index - 1);
            if (stacked) return selectedCategory;
        }
        if (key == Direction.DOWN && index + 1 < controls.size()) return controls.get(index + 1);
        return current;
    }
}
