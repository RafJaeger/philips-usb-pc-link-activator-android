package com.rafjaeger.philipspclink;

/** What the Android player is doing (title, artist, album, state, position). */
final class Media {
    static final Media NONE = new Media("", "", "", "none", -1);

    final String title;
    final String artist;
    final String album;
    /** playing, paused, stopped or none. */
    final String status;
    final long positionS;

    Media(String title, String artist, String album, String status, long positionS) {
        this.title = title == null ? "" : title;
        this.artist = artist == null ? "" : artist;
        this.album = album == null ? "" : album;
        this.status = status == null ? "none" : status;
        this.positionS = positionS;
    }
}
