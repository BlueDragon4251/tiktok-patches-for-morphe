package app.morphe.extension.tiktok.plus.video;

import java.lang.reflect.Method;

import app.morphe.extension.tiktok.plus.BlueTools;

/** TikTok exposes a fractional seek target and millisecond clock on both supported players. */
final class PlaybackBridge {
    private PlaybackBridge() { }

    static Object post(Object panel) {
        if (panel == null) return null;
        Object current = Model.read(panel, "currentAweme");
        return current != null ? current : BlueTools.panelAweme(panel);
    }

    static Object player(Object panel, String aid) {
        if (aid == null || aid.isEmpty() || !aid.equals(Model.string(post(panel), "aid"))) return null;
        return Model.read(panel, "playerManager");
    }

    static boolean seek(Object player, long millis) {
        long duration = Model.number(player, "duration");
        if (duration <= 0 || millis < 0 || millis >= duration) return false;
        try {
            Method seek = player.getClass().getMethod("seek", float.class);
            seek.setAccessible(true);
            Object ok = seek.invoke(player, (float) millis / duration);
            return !Boolean.FALSE.equals(ok);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    // Only loop after seeing the requested point. This prevents a stale pre-seek
    // position, a manual scrub or a transition to another video forcing a jump.
    static final class Replay {
        private final long start;
        private final long end;
        private boolean entered;
        private boolean done;

        Replay(Transcript.Cue cue) { start = cue.jumpTo(); end = cue.end; }

        boolean due(long position) {
            if (done || position < 0) return false;
            if (position >= Math.max(0, start - 500) && position < end) entered = true;
            if (!entered) return false;
            if (position < start - 500 || position > end + 1000) done = true;
            if (done || position < end) return false;
            done = true;
            return true;
        }

        boolean finished() { return done; }
    }
}
