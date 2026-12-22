package net.typeblog.shelter.plus;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

// Finding out from the app file whether the installed Samsung Keyboard port can sync its lists
public class DexTextTest {
    // The same texts as the app looks for
    private static final String CALL = FeatKeyboard.SYNC_CALL;
    private static final String PORT = FeatKeyboard.PORT_CODE;
    // Every build of the port has a small code file with this class, whatever else it can do
    private static final String KEYS = "Lcom/samsung/android/honeyboard/patch/KeyVol;";
    // Larger than what counts as a small code file, and than one piece that is read at a time
    private static final int LARGE = 3 * 1024 * 1024 + 17;

    @Rule
    public TemporaryFolder mFolder = new TemporaryFolder();
    // The port's large code files are stored as they are, most apps have them compressed
    private boolean mStored = false;

    // Code of this size with the texts at these places (place, text, place, text...)
    private static byte[] code(int size, Object... texts) {
        byte[] data = new byte[size];
        Arrays.fill(data, (byte) 'P');   // the first letter of what is looked for, everywhere
        for (int i = 0; i < texts.length; i += 2) {
            byte[] text = ((String) texts[i + 1]).getBytes(StandardCharsets.US_ASCII);
            System.arraycopy(text, 0, data, (Integer) texts[i], text.length);
        }
        return data;
    }

    // An app file with these entries (name, content, name, content...)
    private File apk(Object... entries) throws IOException {
        File file = mFolder.newFile();
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(file))) {
            for (int i = 0; i < entries.length; i += 2) {
                ZipEntry e = new ZipEntry((String) entries[i]);
                byte[] data = (byte[]) entries[i + 1];
                if (mStored) {
                    CRC32 crc = new CRC32();
                    crc.update(data);
                    e.setMethod(ZipEntry.STORED);
                    e.setSize(data.length);
                    e.setCrc(crc.getValue());
                }
                out.putNextEntry(e);
                out.write(data);
                out.closeEntry();
            }
        }
        return file;
    }

    // As the port's releases are packed: two small code files beside Samsung's large ones
    @Test
    public void theReleasesOfThePort() throws IOException {
        for (boolean stored : new boolean[]{false, true}) {
            mStored = stored;
            File v5 = apk("classes.dex", code(LARGE), "classes2.dex", code(LARGE, 77, CALL),
                    "classes3.dex", code(30_000, 9, KEYS),
                    "classes4.dex", code(52_000, 100, PORT, 40_000, CALL));
            assertTrue(DexText.contains(v5, CALL, PORT));
            assertTrue(DexText.contains(v5, CALL, null));
            File v4 = apk("classes.dex", code(LARGE), "classes2.dex", code(LARGE),
                    "classes3.dex", code(30_000, 9, KEYS), "classes4.dex", code(17_000, 100, PORT));
            assertFalse(DexText.contains(v4, CALL, PORT));
            assertFalse(DexText.contains(v4, CALL, null));
        }
    }

    // The shortcut: the port's class in a small file without the call is a "no", and the large
    // files are not read (this one would say otherwise)
    @Test
    public void thePortsSmallFileDecidesWithoutTheLargeOnes() throws IOException {
        File file = apk("classes.dex", code(LARGE, 1000, CALL), "classes2.dex", code(17_000, 5, PORT));
        assertFalse(DexText.contains(file, CALL, PORT));
        assertTrue(DexText.contains(file, CALL, null));
    }

    // A later release that packs its code differently must not be taken for an old one
    @Test
    public void aReleasePackedIntoALargeFileIsFound() throws IOException {
        for (boolean stored : new boolean[]{false, true}) {
            mStored = stored;
            assertTrue(DexText.contains(apk("classes.dex", code(LARGE, 500, PORT, LARGE - 14, CALL),
                    "classes2.dex", code(30_000, 9, KEYS)), CALL, PORT));
        }
    }

    @Test
    public void aReleaseSplitOverTwoSmallFilesIsFound() throws IOException {
        assertTrue(DexText.contains(apk("classes.dex", code(LARGE), "classes2.dex", code(17_000, 5, PORT),
                "classes3.dex", code(9_000, 5, KEYS), "classes4.dex", code(9_000, 5, CALL)), CALL, PORT));
    }

    @Test
    public void someoneElsesBuildIsReadToTheEnd() throws IOException {
        assertFalse(DexText.contains(apk("classes.dex", code(LARGE), "classes2.dex", code(LARGE)), CALL, PORT));
        assertTrue(DexText.contains(apk("classes.dex", code(LARGE), "classes2.dex", code(LARGE, 9, CALL)), CALL, PORT));
    }

    // Texts across the border of two pieces that are read one after the other
    @Test
    public void aTextAcrossTwoPiecesIsFound() throws IOException {
        for (int at = 65_536 - CALL.length() - 1; at <= 65_537; at++) {
            assertTrue("at " + at, DexText.contains(apk("classes.dex", code(200_000, at, CALL)), CALL, PORT));
        }
        for (int at = 131_072 - 100; at <= 131_073; at++) {
            assertTrue("at " + at, DexText.contains(apk("classes.dex", code(200_000, at, CALL)), CALL, PORT));
        }
        // The mark too: missed, the large file would be read and say otherwise
        for (int at = 65_536 - PORT.length() - 1; at <= 65_537; at += 6) {
            assertFalse("at " + at, DexText.contains(apk("classes.dex", code(LARGE, 9, CALL),
                    "classes2.dex", code(200_000, at, PORT)), CALL, PORT));
        }
    }

    @Test
    public void onlyTheCodeAndroidLoadsCounts() throws IOException {
        // The text in another file, in a folder, and behind a gap in the numbers
        assertFalse(DexText.contains(apk("classes.dex", code(1_000), "assets/classes2.dex", code(1_000, 0, CALL),
                "notes.txt", code(1_000, 0, CALL), "classes3.dex", code(1_000, 0, CALL)), CALL, PORT));
    }

    @Test
    public void anAppWithoutCodeHasNoText() throws IOException {
        assertFalse(DexText.contains(apk("AndroidManifest.xml", code(100)), CALL, PORT));
        assertFalse(DexText.contains(apk("classes.dex", new byte[0]), CALL, PORT));
        assertFalse(DexText.contains(apk("classes.dex", code(3)), CALL, PORT));
    }

    @Test
    public void aFileThatIsNoAppFileIsAnErrorNotANo() throws IOException {
        File broken = mFolder.newFile();
        try (FileOutputStream out = new FileOutputStream(broken)) {
            out.write(code(5_000, 10, CALL));
        }
        for (File file : Arrays.asList(broken, new File(mFolder.getRoot(), "gone.apk"))) {
            try {
                DexText.contains(file, CALL, PORT);
            } catch (IOException e) {
                continue;
            }
            fail("no error for " + file.getName());
        }
    }

    // What the answer means for the switch
    @Test
    public void tooOldOnlyWhenThatIsKnown() {
        FeatKeyboard.State s = new FeatKeyboard.State();
        assertFalse("not installed", s.tooOld());
        s.personalInstalled = s.workInstalled = s.declares = true;
        assertFalse("its app file could not be read", s.tooOld());
        s.syncs = true;
        assertFalse("release v5", s.tooOld());
        s.syncs = false;
        assertTrue("release v4", s.tooOld());
        s.syncs = null;
        s.declares = false;
        assertTrue("does not ask for the permission", s.tooOld());
        // Only in the work profile: whether it asks for the permission is not known from here
        s.personalInstalled = false;
        assertFalse(s.tooOld());
        s.syncs = false;
        assertTrue(s.tooOld());
    }
}
