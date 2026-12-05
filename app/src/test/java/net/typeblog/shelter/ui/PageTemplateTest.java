package net.typeblog.shelter.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

// The parts of the page template that need no phone
public class PageTemplateTest {
    private static String drop(String s) {
        CharSequence out = WorkSettingsFragments.Base.dropFullStop(s);
        return out == null ? null : out.toString();
    }

    @Test
    public void oneSentenceStateLosesItsFullStop() {
        assertEquals("One-tap fixes for apps that misbehave in a work profile",
                drop("One-tap fixes for apps that misbehave in a work profile."));
        assertEquals("كل شيء على ما يرام", drop("كل شيء على ما يرام."));
        assertEquals("一切正常", drop("一切正常。"));
    }

    @Test
    public void otherTextStaysAsItIs() {
        // Several sentences
        assertEquals("Off. Turn it on first.", drop("Off. Turn it on first."));
        assertEquals("Is it on? Yes.", drop("Is it on? Yes."));
        assertEquals("Two lines.\nSecond.", drop("Two lines.\nSecond."));
        // An ellipsis, no full stop, nothing
        assertEquals("Loading...", drop("Loading..."));
        assertEquals("On", drop("On"));
        assertEquals(".", drop("."));
        assertEquals("", drop(""));
        assertNull(drop(null));
        // A number with a decimal point is not two sentences
        assertEquals("Version 1.9", drop("Version 1.9."));
    }
}
