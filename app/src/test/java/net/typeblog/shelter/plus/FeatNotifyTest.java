package net.typeblog.shelter.plus;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

// The break-through list (people and words) as people type it, in any language
public class FeatNotifyTest {
    @Test
    public void splitsOnLatinSeparators() {
        assertEquals(Arrays.asList("Anna", "Bob", "Carl", "Dina"),
                FeatNotify.splitList("Anna, Bob;Carl\n Dina "));
    }

    @Test
    public void splitsOnArabicComma() {
        assertEquals(Arrays.asList("أحمد", "سارة", "boss"),
                FeatNotify.splitList("أحمد، سارة؛ boss"));
    }

    @Test
    public void splitsOnChineseAndJapaneseCommas() {
        assertEquals(Arrays.asList("张三", "李四", "田中", "urgent"),
                FeatNotify.splitList("张三，李四、田中　；urgent"));
    }

    @Test
    public void leavesOutEmptyParts() {
        assertEquals(Collections.singletonList("Anna"), FeatNotify.splitList(" ,، Anna ，、 "));
        assertEquals(Collections.emptyList(), FeatNotify.splitList(""));
        assertEquals(Collections.emptyList(), FeatNotify.splitList(null));
    }

    @Test
    public void keepsSpacesInsideANameOrPhrase() {
        assertEquals(Arrays.asList("Anna Smith", "call me"), FeatNotify.splitList("Anna Smith, call me"));
    }
}
