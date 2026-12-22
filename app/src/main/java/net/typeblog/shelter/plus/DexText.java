package net.typeblog.shelter.plus;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

// Looks for a text in the code of an app: in classes.dex, classes2.dex and so on of its app file,
// the files Android itself loads. It only reads the file; nothing of the app runs. Plain Java, so
// that it can be tested on a computer (DexTextTest).
final class DexText {
    // Up to this size a code file is a small one: looked at before the large ones
    private static final long SMALL = 1024 * 1024;

    private static final int NOTHING = 0, MARK = 1, TEXT = 2;

    private DexText() {
    }

    // Whether the app's code holds the text (plain ASCII).
    // mark: a text that is always in the same code file as the wanted one. When a small file has
    // the mark, and no small file has the text, the answer is "no" without a look at the large
    // ones (tens of megabytes). null: the large ones are looked at in any case.
    static boolean contains(File apk, String text, @Nullable String mark) throws IOException {
        byte[] wanted = text.getBytes(StandardCharsets.US_ASCII);
        byte[] marked = mark == null ? null : mark.getBytes(StandardCharsets.US_ASCII);
        try (ZipFile zip = new ZipFile(apk)) {
            List<ZipEntry> large = new ArrayList<>();
            boolean sawMark = false;
            // Numbered without a gap: Android stops at the first one that is missing, too
            for (int i = 1; ; i++) {
                ZipEntry e = zip.getEntry(i == 1 ? "classes.dex" : "classes" + i + ".dex");
                if (e == null) break;
                if (e.getSize() < 0 || e.getSize() > SMALL) {
                    large.add(e);
                    continue;
                }
                int found = find(zip, e, wanted, marked);
                if (found == TEXT) return true;
                if (found == MARK) sawMark = true;
            }
            if (sawMark) return false;
            for (ZipEntry e : large) {
                if (find(zip, e, wanted, null) == TEXT) return true;
            }
            return false;
        }
    }

    // What of the two is in this file; the search ends as soon as the text is found
    private static int find(ZipFile zip, ZipEntry e, byte[] text, @Nullable byte[] mark) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        int overlap = Math.max(text.length, mark == null ? 0 : mark.length) - 1;
        int found = NOTHING;
        try (InputStream in = zip.getInputStream(e)) {
            int kept = 0, n;
            while ((n = in.read(buffer, kept, buffer.length - kept)) > 0) {
                int length = kept + n;
                if (has(buffer, length, text)) return TEXT;
                if (mark != null && found == NOTHING && has(buffer, length, mark)) found = MARK;
                // A text may begin at the end of this piece and go on in the next one
                kept = Math.min(length, overlap);
                System.arraycopy(buffer, length - kept, buffer, 0, kept);
            }
        }
        return found;
    }

    private static boolean has(byte[] data, int length, byte[] text) {
        byte first = text[0];
        for (int i = 0; i <= length - text.length; i++) {
            if (data[i] != first) continue;
            int j = 1;
            while (j < text.length && data[i + j] == text[j]) j++;
            if (j == text.length) return true;
        }
        return false;
    }
}
