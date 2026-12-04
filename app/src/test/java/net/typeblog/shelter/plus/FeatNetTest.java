package net.typeblog.shelter.plus;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.util.Arrays;

// The parts of the network features that need no phone: reading filter lists, the packed
// domain sets, and building and rewriting DNS messages
public class FeatNetTest {
    @Test
    public void parsesListLines() {
        assertEquals("ads.example.com", NetLists.parseLine("ads.example.com"));
        assertEquals("ads.example.com", NetLists.parseLine("0.0.0.0 ads.example.com"));
        assertEquals("ads.example.com", NetLists.parseLine("127.0.0.1\tAds.Example.com # comment"));
        assertEquals("ads.example.com", NetLists.parseLine("||ads.example.com^"));
        assertEquals("ads.example.com", NetLists.parseLine("*.ads.example.com"));
        assertNull(NetLists.parseLine("# Title: a list"));
        assertNull(NetLists.parseLine("! Adblock comment"));
        assertNull(NetLists.parseLine(""));
        assertNull(NetLists.parseLine("localhost"));
        assertNull(NetLists.parseLine("0.0.0.0 0.0.0.0"));
        assertNull(NetLists.parseLine("1.2.3.4"));
        assertNull(NetLists.parseLine("bad name.com/x"));
    }

    @Test
    public void domainSetFindsAndSurvivesSaving() throws Exception {
        NetLists.DomainSet set = NetLists.DomainSet.build(Arrays.asList(
                "b.example.com", "a.example.com", "a.example.com", "tracker.net", "x.org"));
        assertEquals(4, set.size());
        assertTrue(set.contains("a.example.com"));
        assertTrue(set.contains("tracker.net"));
        assertTrue(set.contains("x.org"));
        assertFalse(set.contains("example.com"));
        assertFalse(set.contains("c.example.com"));
        assertFalse(set.contains("tracker.ne"));
        File f = File.createTempFile("netlist", ".bin");
        try {
            set.save(f);
            NetLists.DomainSet back = NetLists.DomainSet.load(f);
            assertEquals(4, back.size());
            assertTrue(back.contains("b.example.com"));
            assertFalse(back.contains("z.example.com"));
        } finally {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    @Test
    public void emptyDomainSet() {
        NetLists.DomainSet set = NetLists.DomainSet.build(Arrays.asList());
        assertEquals(0, set.size());
        assertFalse(set.contains("a.com"));
    }

    @Test
    public void buildsQueries() {
        byte[] q = DnsFilter.buildQuery("www.google.com", 28);
        assertEquals("www.google.com", DnsFilter.queryName(q));
        assertEquals(28, DnsFilter.queryType(q));
    }

    @Test
    public void safeSearchNames() {
        assertEquals("forcesafesearch.google.com", DnsFilter.safeTarget("www.google.com"));
        assertEquals("forcesafesearch.google.com", DnsFilter.safeTarget("www.google.co.uk"));
        assertEquals("forcesafesearch.google.com", DnsFilter.safeTarget("google.de"));
        assertEquals("strict.bing.com", DnsFilter.safeTarget("www.bing.com"));
        assertEquals("safe.duckduckgo.com", DnsFilter.safeTarget("duckduckgo.com."));
        assertNull(DnsFilter.safeTarget("mail.google.com"));
        assertNull(DnsFilter.safeTarget("www.google.org"));
        assertNull(DnsFilter.safeTarget("google.com.evil.net"));
        assertNull(DnsFilter.safeTarget("example.com"));
    }

    @Test
    public void rewritesAnswersToTheQuestion() {
        byte[] query = DnsFilter.buildQuery("www.bing.com", 1);
        // An answer for strict.bing.com: a CNAME, then an address
        byte[] upstream = {
                0x12, 0x34, (byte) 0x81, (byte) 0x80, 0, 1, 0, 2, 0, 0, 0, 0,
                // question: strict.bing.com A IN
                6, 's', 't', 'r', 'i', 'c', 't', 4, 'b', 'i', 'n', 'g', 3, 'c', 'o', 'm', 0, 0, 1, 0, 1,
                // CNAME: pointer to the question name, type 5, class 1, ttl 300, 2 bytes: pointer
                (byte) 0xc0, 0x0c, 0, 5, 0, 1, 0, 0, 1, 0x2c, 0, 2, (byte) 0xc0, 0x0c,
                // A: 204.79.197.220, ttl 120
                (byte) 0xc0, 0x0c, 0, 1, 0, 1, 0, 0, 0, 120, 0, 4, (byte) 204, 79, (byte) 197, (byte) 220,
        };
        byte[] r = DnsFilter.rewrite(query, upstream, 1);
        assertEquals(query[0], r[0]);
        assertEquals(query[1], r[1]);
        assertEquals((byte) 0x80, r[3]);           // no error
        assertEquals(1, r[7]);                     // one answer
        assertEquals("www.bing.com", DnsFilter.queryName(r));
        byte[] address = Arrays.copyOfRange(r, r.length - 4, r.length);
        assertArrayEquals(new byte[]{(byte) 204, 79, (byte) 197, (byte) 220}, address);
        // The answer's name points at the question
        int answerStart = r.length - 16;
        assertEquals((byte) 0xc0, r[answerStart]);
        assertEquals(0x0c, r[answerStart + 1]);
    }

    @Test
    public void emptyAnswerKeepsTheQuestion() {
        byte[] query = DnsFilter.buildQuery("www.youtube.com", 65);
        byte[] r = DnsFilter.emptyAnswer(query);
        assertEquals("www.youtube.com", DnsFilter.queryName(r));
        assertEquals((byte) 0x80, r[3]);
        assertEquals(0, r[7]);
    }
}
