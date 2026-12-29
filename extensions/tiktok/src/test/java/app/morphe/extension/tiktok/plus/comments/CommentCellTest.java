package app.morphe.extension.tiktok.plus.comments;

import android.content.Context;
import android.graphics.Color;
import android.view.View;

import com.ss.android.ugc.aweme.comment.model.Comment;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28)
public class CommentCellTest {
    private static class Manager {
        private final Comment bound;
        Manager(Comment bound) { this.bound = bound; }
    }

    private static final class ReplyManager extends Manager {
        private static final Comment shared = new Comment();
        private final Comment extra;
        ReplyManager(Comment bound, Comment extra) {
            super(bound);
            this.extra = extra;
        }
    }

    @Test public void textlessReplyUsesInheritedModelDespiteInvalidPlaceholder() throws Exception {
        Comment reply = new Comment();
        reply.root = "91";
        Comment placeholder = new Comment();
        placeholder.cid = "0";
        ReplyManager manager = new ReplyManager(reply, placeholder);
        CommentTracker.Cell row = CommentTracker.resolve(manager);
        assertNotNull(row);
        assertEquals("91", row.root);
        assertEquals("800", row.aid);
        assertEquals("Comment …012345", row.snippet);

        placeholder.cid = "77";
        placeholder.aid = 0;
        assertEquals(reply.cid, CommentTracker.resolve(manager).id);
        assertNull(CommentTracker.resolve(new ReplyManager(null, placeholder)));
    }

    @Test public void duplicateReferencesAreSafeButDistinctModelsAreAmbiguous() throws Exception {
        Comment reply = new Comment(), parent = new Comment();
        parent.cid = "91";
        reply.root = parent.cid;
        assertEquals(reply.cid, CommentTracker.resolve(new ReplyManager(reply, reply)).id);
        assertNull(CommentTracker.resolve(new ReplyManager(reply, parent)));
        assertNull(CommentTracker.resolve(new ReplyManager(parent, reply)));
        assertNull(CommentTracker.resolve(null));
    }

    @Test public void nestedRepliesPreferTheThreadRootOverIntermediateParents() {
        Comment reply = new Comment();
        reply.root = "91";
        reply.reply = "92";
        reply.direct = "93";
        CommentTracker.Cell row = new CommentTracker.Cell(reply);
        assertEquals("91", row.root);
        assertEquals("6789012345", row.id);
        assertEquals("800", row.aid);

        reply.root = "0";
        assertEquals("92", new CommentTracker.Cell(reply).root);
        reply.reply = "broken";
        assertEquals("93", new CommentTracker.Cell(reply).root);
        reply.direct = null;
        assertEquals(reply.cid, new CommentTracker.Cell(reply).root);
        assertEquals(reply.cid, new CommentTracker.Cell(new Comment()).root);
    }

    @Test public void savedRootIsSharedBySiblingsButNewnessDependsOnEachReplyTime() {
        Context context = RuntimeEnvironment.getApplication();
        Visits.clear(context);
        try {
            Comment parent = new Comment();
            parent.cid = "900";
            parent.created = 1_799_999_900L;
            CommentTracker.Cell top = new CommentTracker.Cell(parent);
            Visits previous = new Visits(context, "11", top.aid, 1_800_000_000L);
            previous.watch(top.root, true);

            Visits current = new Visits(context, "11", top.aid, 1_800_000_020L);
            Comment reply = new Comment();
            reply.root = parent.cid;
            reply.reply = "901";
            CommentTracker.Cell fresh = new CommentTracker.Cell(reply);
            reply.cid = "902";
            reply.created = "1799999999";
            CommentTracker.Cell old = new CommentTracker.Cell(reply);
            assertTrue(current.watched(fresh.root));
            assertTrue(current.watched(old.root));
            assertTrue(current.isNew(fresh.created));
            assertFalse(current.isNew(old.created));
            assertFalse(current.isNew(top.created));
            assertEquals(1, Visits.bookmarks(context, "11").size());
            current.watch(old.root, false);
            assertFalse(current.watched(fresh.root));
        } finally {
            Visits.clear(context);
        }
    }

    @Test public void missingAndMalformedFieldsDoNotCreateValidIdsOrTimestamps() {
        for (String invalid : new String[] { null, "", "0", "012", "1/2", "-1", "12?x", "7 ", "1\n",
                "12345678901234567890123456" }) {
            assertFalse(CommentTracker.valid(invalid));
        }
        assertTrue(CommentTracker.valid("1"));
        assertTrue(CommentTracker.valid("9876543210987654321"));
        CommentTracker.Cell absent = new CommentTracker.Cell(new Object());
        assertFalse(CommentTracker.valid(absent.id));
        assertFalse(CommentTracker.valid(absent.aid));
        assertEquals(0, absent.created);
        Comment item = new Comment();
        item.created = "unknown";
        assertEquals(0, new CommentTracker.Cell(item).created);
        item.created = null;
        assertEquals(0, new CommentTracker.Cell(item).created);
    }

    @Test public void commentPreviewIsSingleLineBoundedAndHasAnIdFallback() {
        Comment item = new Comment();
        item.text = "  First\nsecond  ";
        assertEquals("First second", new CommentTracker.Cell(item).snippet);
        item.text = "  ";
        assertTrue(new CommentTracker.Cell(item).snippet.endsWith("012345"));
        item.text = "01234567890123456789012345678901234567890123456789012345678901234567890";
        assertEquals(item.text.substring(0, 64), new CommentTracker.Cell(item).snippet);
    }

    @Test public void markerIsUpdatedInPlaceAndRemovedWhenARecycledRowIsNoLongerMarked() {
        View view = new View(RuntimeEnvironment.getApplication());
        view.layout(0, 0, 320, 100);
        CommentTracker.Cell row = new CommentTracker.Cell(new Comment());
        assertFalse(row.attached);
        row.mark(view, false, true);
        assertTrue(row.attached);
        int saved = row.stripe.getColor();
        assertTrue(Color.blue(saved) > Color.green(saved));
        assertTrue(row.stripe.getBounds().width() > 0);
        assertEquals(0, row.stripe.getBounds().left);

        row.mark(view, true, true);
        int fresh = row.stripe.getColor();
        assertNotEquals(saved, fresh);
        assertTrue(Color.green(fresh) > Color.red(fresh));
        row.mark(view, true, false);
        assertEquals(fresh, row.stripe.getColor());
        row.mark(view, false, false);
        assertFalse(row.attached);
        row.remove(view);
        assertFalse(row.attached);
    }
}
