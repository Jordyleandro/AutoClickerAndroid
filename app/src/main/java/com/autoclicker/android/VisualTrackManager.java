package com.autoclicker.android;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Mantiene identidades temporales para regiones candidatas entre capturas.
 * No identifica personas: solo enlaza regiones visuales cercanas.
 */
final class VisualTrackManager {
    private static final long MAX_AGE_MS = 1200L;
    private static final float SMOOTHING = 0.35f;

    static final class Track {
        final int id;
        final int centerX;
        final int centerY;
        final int width;
        final int height;
        final long lastSeenMs;

        Track(int id, int centerX, int centerY, int width, int height,
              long lastSeenMs) {
            this.id = id;
            this.centerX = centerX;
            this.centerY = centerY;
            this.width = width;
            this.height = height;
            this.lastSeenMs = lastSeenMs;
        }
    }

    private static final class MutableTrack {
        final int id;
        float x;
        float y;
        int width;
        int height;
        long lastSeenMs;

        MutableTrack(int id, ScreenCaptureService.Detection detection,
                     long nowMs) {
            this.id = id;
            x = detection.centerX;
            y = detection.centerY;
            width = detection.width;
            height = detection.height;
            lastSeenMs = nowMs;
        }
    }

    private final List<MutableTrack> tracks = new ArrayList<>();
    private int nextId = 1;

    synchronized List<Track> update(
            List<ScreenCaptureService.Detection> detections, long nowMs) {
        boolean[] used = new boolean[tracks.size()];

        for (ScreenCaptureService.Detection detection : detections) {
            int bestIndex = -1;
            float bestDistance = Float.MAX_VALUE;

            for (int i = 0; i < tracks.size(); i++) {
                if (used[i]) continue;

                MutableTrack candidate = tracks.get(i);
                float dx = candidate.x - detection.centerX;
                float dy = candidate.y - detection.centerY;
                float distance = (float) Math.sqrt(dx * dx + dy * dy);
                float limit = Math.max(70f,
                        Math.max(candidate.width, candidate.height) * 1.4f);

                if (distance <= limit && distance < bestDistance) {
                    bestDistance = distance;
                    bestIndex = i;
                }
            }

            if (bestIndex >= 0) {
                MutableTrack track = tracks.get(bestIndex);
                used[bestIndex] = true;
                track.x += (detection.centerX - track.x) * SMOOTHING;
                track.y += (detection.centerY - track.y) * SMOOTHING;
                track.width = detection.width;
                track.height = detection.height;
                track.lastSeenMs = nowMs;
            } else {
                tracks.add(new MutableTrack(nextId++, detection, nowMs));
                boolean[] expanded = new boolean[tracks.size()];
                System.arraycopy(used, 0, expanded, 0, used.length);
                expanded[tracks.size() - 1] = true;
                used = expanded;
            }
        }

        Iterator<MutableTrack> iterator = tracks.iterator();
        while (iterator.hasNext()) {
            MutableTrack track = iterator.next();
            if (nowMs - track.lastSeenMs > MAX_AGE_MS) {
                iterator.remove();
            }
        }

        List<Track> result = new ArrayList<>();
        for (MutableTrack track : tracks) {
            result.add(new Track(track.id, Math.round(track.x),
                    Math.round(track.y), track.width, track.height,
                    track.lastSeenMs));
        }
        return result;
    }

    synchronized void reset() {
        tracks.clear();
        nextId = 1;
    }
}
