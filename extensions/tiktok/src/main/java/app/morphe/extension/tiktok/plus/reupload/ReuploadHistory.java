package app.morphe.extension.tiktok.plus.reupload;

import android.util.AtomicFile;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;

/** Accessed on a single worker. Store pseudonymous keys and small visual patterns for at most 30 days. */
final class ReuploadHistory {
    static final int CAPACITY = 384;
    static final long RETAIN = 30L * 24L * 60L * 60L * 1000L;
    private static final int MAGIC = 0x42525031;
    private final AtomicFile file;
    private final ArrayList<Entry> entries = new ArrayList<>();
    private boolean loaded;

    ReuploadHistory(File directory) {
        file = new AtomicFile(new File(directory, "blueit_reuploads_v1.bin"));
    }

    private static final class Entry {
        final long account, video, when;
        final VideoPattern pattern;

        Entry(long account, long video, long when, VideoPattern pattern) {
            this.account = account;
            this.video = video;
            this.when = when;
            this.pattern = pattern;
        }
    }

    private static long key(String value) throws NoSuchAlgorithmException {
        byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        return ByteBuffer.wrap(bytes).getLong();
    }

    void clear() {
        entries.clear();
        loaded = true;
        file.delete();
    }

    int remember(String account, String id, VideoPattern pattern, long now) {
        if (!pattern.moving() || !valid(account) || !valid(id)) return VideoPattern.NONE;
        long user, video;
        try {
            user = key(account);
            video = key(account + '\0' + id);
        } catch (NoSuchAlgorithmException unavailable) {
            return VideoPattern.NONE;
        }
        if (!loaded) read();
        int match = VideoPattern.NONE;
        for (int i = entries.size() - 1; i >= 0; i--) {
            Entry old = entries.get(i);
            if (old.when > now || now - old.when >= RETAIN) {
                entries.remove(i);
            } else if (old.account == user) {
                if (old.video == video) entries.remove(i);
                else match = Math.max(match, pattern.compare(old.pattern));
            }
        }
        if (entries.size() >= CAPACITY) entries.remove(0);
        entries.add(new Entry(user, video, now, pattern.snapshot()));
        write();
        return match;
    }

    static boolean valid(String value) {
        return value != null && !value.isEmpty() && value.length() <= 160 && !"0".equals(value)
                && !"-1".equals(value) && !"null".equals(value) && value.indexOf('\0') < 0
                && value.trim().length() == value.length();
    }

    private void read() {
        loaded = true;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(file.openRead()))) {
            if (in.readInt() != MAGIC) return;
            int count = in.readInt();
            if (count < 0 || count > CAPACITY) return;
            for (int i = 0; i < count; i++) {
                long account = in.readLong(), video = in.readLong(), when = in.readLong();
                VideoPattern sample = new VideoPattern(in.readLong());
                for (int k = 0; k < sample.frames.length; k++) {
                    if (!in.readBoolean()) continue;
                    int time = in.readInt();
                    if (sample.slot(time) != k) throw new IOException("Invalid landmark");
                    sample.frames[k] = new VideoPattern.Frame(time, in.readLong(), in.readLong());
                }
                if (when > 0 && sample.moving()) entries.add(new Entry(account, video, when, sample));
            }
        } catch (IOException | RuntimeException badCache) {
            entries.clear();
        }
    }

    private void write() {
        FileOutputStream stream = null;
        try {
            stream = file.startWrite();
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(stream));
            out.writeInt(MAGIC);
            out.writeInt(entries.size());
            for (Entry entry : entries) {
                out.writeLong(entry.account);
                out.writeLong(entry.video);
                out.writeLong(entry.when);
                out.writeLong(entry.pattern.duration);
                for (VideoPattern.Frame frame : entry.pattern.frames) {
                    out.writeBoolean(frame != null);
                    if (frame == null) continue;
                    out.writeInt(frame.ms);
                    out.writeLong(frame.tone);
                    out.writeLong(frame.edge);
                }
            }
            out.flush();
            file.finishWrite(stream);
        } catch (IOException | RuntimeException unavailable) {
            if (stream != null) file.failWrite(stream);
        }
    }
}
