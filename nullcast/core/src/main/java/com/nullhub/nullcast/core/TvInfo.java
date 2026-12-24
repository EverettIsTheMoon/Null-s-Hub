package com.nullhub.nullcast.core;

/** What a TV tells the headset about itself. Heights are the tallest 16:9 60 fps video it decodes. */
public final class TvInfo {
    public final String id, name;
    public final int maxAvcHeight, maxHevcHeight;

    public TvInfo(String id, String name, int maxAvcHeight, int maxHevcHeight) {
        this.id = id;
        this.name = name;
        this.maxAvcHeight = maxAvcHeight;
        this.maxHevcHeight = maxHevcHeight;
    }
}
