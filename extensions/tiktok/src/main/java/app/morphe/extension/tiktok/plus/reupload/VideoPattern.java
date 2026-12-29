package app.morphe.extension.tiktok.plus.reupload;

/**
 * Five short temporal landmarks, each represented by two 64-bit luminance comparisons.
 * The centre crop excludes the outermost edges, where letterboxing and channel logos are common.
 */
final class VideoPattern {
    static final int GRID = 12, COUNT = 5;
    static final int NONE = 0, POSSIBLE = 1, STRONG = 2;
    final long duration;
    final Frame[] frames = new Frame[COUNT];

    VideoPattern(long duration) { this.duration = duration; }

    VideoPattern snapshot() {
        VideoPattern copy = new VideoPattern(duration);
        System.arraycopy(frames, 0, copy.frames, 0, COUNT);
        return copy;
    }

    // Sampling is tied to player time rather than polling frequency or time spent paused.
    int slot(long ms) {
        if (duration < 4000 || duration > 7_200_000 || ms < 300 || ms >= duration) return -1;
        long spacing = Math.min(900L, (duration - 600L) / 4L);
        long late = Math.max(300L + spacing * 4L, Math.min(10_000L, duration * 45L / 100L));
        if (ms >= late) return ms - late <= 1050 ? 4 : -1;
        int previous = (int) Math.min(3L, (ms - 300L) / spacing);
        return ms - (300L + previous * spacing) <= 1050 ? previous : -1;
    }

    static final class Frame {
        final long tone, edge;
        final int ms;

        Frame(int ms, long tone, long edge) {
            this.ms = ms;
            this.tone = tone;
            this.edge = edge;
        }

        int distance(Frame other) {
            return Long.bitCount(tone ^ other.tone) + Long.bitCount(edge ^ other.edge);
        }
    }

    static final class Sample {
        final Frame frame;
        final String reason;

        Sample(Frame frame, String reason) {
            this.frame = frame;
            this.reason = reason;
        }
    }

    static Frame sample(int[] pixels, int ms) {
        return inspect(pixels, ms).frame;
    }

    // Only the fingerprint or a fixed diagnostic leaves the temporary pixel grid.
    static Sample inspect(int[] pixels, int ms) {
        if (pixels.length != GRID * GRID) return new Sample(null, "Invalid grid.");
        int sum = 0, squares = 0, min = 255, max = 0;
        for (int y = 2; y < 10; y++) {
            for (int x = 2; x < 10; x++) {
                int pixel = pixels[y * GRID + x];
                if ((pixel >>> 24) < 220) {
                    // TextureView.getBitmap may return the unchanged zero-filled target on failure.
                    for (int p : pixels) if (p != 0) return new Sample(null, "Transparent video frame.");
                    return new Sample(null, "Empty video copy.");
                }
                int value = luminance(pixel);
                sum += value;
                squares += value * value;
                min = Math.min(min, value);
                max = Math.max(max, value);
            }
        }
        if (max - min < 48 || 64L * squares - (long) sum * sum < 16 * 16 * 64 * 64) {
            return new Sample(null, "Low video contrast.");
        }
        long tone = 0L, edge = 0L;
        for (int y = 2; y < 10; y++) {
            for (int x = 2; x < 10; x++) {
                int index = y * GRID + x;
                int step = (x + y) % 2 == 0 ? 1 : GRID;
                tone = tone << 1 | (luminance(pixels[index]) * 64 >= sum ? 1 : 0);
                edge = edge << 1 | (luminance(pixels[index + step]) > luminance(pixels[index - step]) ? 1 : 0);
            }
        }
        int lights = Long.bitCount(tone);
        if (lights < 7 || lights > 57) return new Sample(null, "Too little detail.");
        return new Sample(new Frame(ms, tone, edge), null);
    }

    private static int luminance(int rgb) {
        return (54 * ((rgb >> 16) & 255) + 183 * ((rgb >> 8) & 255) + 19 * (rgb & 255)) >> 8;
    }

    boolean moving() {
        for (int i = 0; i < COUNT - 2; i++) {
            if (frames[i] == null) continue;
            for (int j = i + 1; j < COUNT - 1; j++) {
                if (frames[j] == null || frames[i].distance(frames[j]) < 15) continue;
                for (int k = j + 1; k < COUNT; k++) {
                    if (frames[k] != null && frames[k].distance(frames[i]) >= 15
                            && frames[k].distance(frames[j]) >= 15) return true;
                }
            }
        }
        return false;
    }

    int compare(VideoPattern other) {
        long drift = Math.abs(duration - other.duration);
        if (drift > Math.min(500, Math.max(150, duration / 50))) return NONE;
        int matched = 0, sum = 0, worst = 0;
        boolean late = false;
        int movement = 0;
        Frame previous = null;
        for (int i = 0; i < COUNT; i++) {
            Frame a = frames[i], b = other.frames[i];
            if (a == null || b == null || Math.abs(a.ms - b.ms) > 720) continue;
            int distance = a.distance(b);
            if (distance > 19) return NONE;
            worst = Math.max(worst, distance);
            sum += distance;
            matched++;
            late |= i == 4;
            if (previous != null && previous.distance(a) >= 15 && a.ms - previous.ms >= 380) movement++;
            previous = a;
        }
        if (matched < 3 || movement < 2 || sum > 13 * matched || !moving() || !other.moving()) return NONE;
        // A shared intro alone must not trigger an automatic advance. Require confirmation
        // well into the video, a close duration and strong agreement at every landmark.
        return matched >= 4 && late && frames[4].ms >= duration / 4 && drift <= 120
                && movement >= 3 && worst <= 8 && sum <= 5 * matched ? STRONG : POSSIBLE;
    }
}
