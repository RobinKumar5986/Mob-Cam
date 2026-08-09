package com.kgjr.mobcam.helpers;

public enum WhiteBalancePreset {
    TUNGSTEN(85),
    INCANDESCENT(75),
    SUNNY(40),
    CLOUDY(60),
    SUNSET(92);

    public final int sliderPosition;

    WhiteBalancePreset(int sliderPosition) {
        this.sliderPosition = sliderPosition;
    }
}