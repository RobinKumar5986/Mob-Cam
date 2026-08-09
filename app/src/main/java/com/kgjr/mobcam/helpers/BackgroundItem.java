package com.kgjr.mobcam.helpers;

public class BackgroundItem {

    public enum ItemType {
        PRESET, // one of the built-in backgrounds (BG1, BG2, ...)
        CUSTOM, // the user's own picked photo — only present once one is picked
        ADD     // the "+" tile that opens the image picker, always present
    }

    public final ItemType type;
    public final BackgroundOption option; // null for ADD
    public final int drawableRes;         // used for PRESET only
    public final String imageUri;         // used for CUSTOM only

    public static BackgroundItem preset(BackgroundOption option, int drawableRes) {
        return new BackgroundItem(ItemType.PRESET, option, drawableRes, null);
    }

    public static BackgroundItem custom(String imageUri) {
        return new BackgroundItem(ItemType.CUSTOM, BackgroundOption.CUSTOM, 0, imageUri);
    }

    public static BackgroundItem addButton() {
        return new BackgroundItem(ItemType.ADD, null, 0, null);
    }

    private BackgroundItem(ItemType type, BackgroundOption option, int drawableRes, String imageUri) {
        this.type = type;
        this.option = option;
        this.drawableRes = drawableRes;
        this.imageUri = imageUri;
    }
}