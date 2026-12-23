package net.typeblog.shelter.plus;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ReleaseTextTest {
    @Test
    public void takesTheFirstLinesWithoutMarks() {
        String md = "Shelter Plus 2.1.2 fixes **two** problems.\r\n\r\n## What's new\r\n"
                + "- The notice names `the setting`\r\n* See [the list](https://example.org/a_b)\r\n\r\n---\r\nEnd";
        assertEquals("Shelter Plus 2.1.2 fixes two problems.\n• The notice names the setting\n• See the list\nEnd",
                ReleaseText.summary(md, 400));
    }

    @Test
    public void keepsWholeLinesOnly() {
        assertEquals("one two\nthree", ReleaseText.summary("one two\nthree\nfour five six", 16));
        // Exactly as long as allowed
        assertEquals("one two\nthree", ReleaseText.summary("one two\nthree", 13));
        assertEquals("one two", ReleaseText.summary("one two\nthree", 12));
    }

    @Test
    public void cutsALongFirstLineAtAWord() {
        String s = ReleaseText.summary("alpha beta gamma delta epsilon", 20);
        assertEquals("alpha beta gamma…", s);
        assertTrue(s.length() <= 20);
        // No space to cut at
        assertEquals("abcdefghi…", ReleaseText.summary("abcdefghijklmnop", 10));
    }

    @Test
    public void neverSplitsOneCharacter() {
        String s = ReleaseText.summary("abcd\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00", 6);
        assertEquals("abcd…", s);
        assertFalse(Character.isHighSurrogate(s.charAt(s.length() - 2)));
    }

    @Test
    public void copesWithNothing() {
        assertEquals("", ReleaseText.summary(null, 100));
        assertEquals("", ReleaseText.summary("", 100));
        assertEquals("", ReleaseText.summary("## Only a heading\n\n", 100));
        assertEquals("", ReleaseText.summary("text", 1));
    }

    @Test
    public void whenToCheckNext() {
        long h = 3600_000L, now = 1000 * h;
        // Never checked: soon
        assertEquals(now + 60_000L, Updater.nextCheck(now, 0, 0));
        // Checked just now: in six hours
        assertEquals(now + 6 * h, Updater.nextCheck(now, now, now));
        // Tried without success: again in an hour, not at once
        assertEquals(now + h, Updater.nextCheck(now, now - 20 * h, now));
        // The clock was set back: times in the future do not count
        assertEquals(now + 60_000L, Updater.nextCheck(now, now + 50 * h, now + 50 * h));
        // Overdue: soon, never in the past
        assertEquals(now + 60_000L, Updater.nextCheck(now, now - 30 * h, now - 30 * h));
    }

    @Test
    public void whenOpeningIsAReasonToCheck() {
        long h = 3600_000L, m = 60_000L, now = 1000 * h;
        assertTrue(Updater.dueOnOpen(now, 0, 0));
        assertTrue(Updater.dueOnOpen(now, now - 2 * h, now - 2 * h));
        assertFalse(Updater.dueOnOpen(now, now - 30 * m, now - 30 * m));
        // Failed five minutes ago: not again at every opening
        assertFalse(Updater.dueOnOpen(now, now - 9 * h, now - 5 * m));
        assertTrue(Updater.dueOnOpen(now, now - 9 * h, now - 11 * m));
        // The clock was set back
        assertTrue(Updater.dueOnOpen(now, now + 9 * h, now + 9 * h));
    }

    @Test
    public void versionsCompareByTheirNumbers() {
        assertTrue(Updater.compareVersions("2.1.2", "2.1.1") > 0);
        assertTrue(Updater.compareVersions("2.1.10", "2.1.9") > 0);
        assertEquals(0, Updater.compareVersions("2.1.2", "2.1.2"));
        assertTrue(Updater.compareVersions("2.1.1", "2.1.1-3-gabc1234") < 0);
        assertTrue(Updater.compareVersions("2.1.2", "2.1.1-3-gabc1234") > 0);
    }
}
