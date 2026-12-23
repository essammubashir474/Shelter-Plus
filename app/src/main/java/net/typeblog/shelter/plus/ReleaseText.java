package net.typeblog.shelter.plus;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

// The first lines of a release's text, for the notification and the card about a new version.
// The text is written for GitHub (Markdown); here it becomes plain lines without marks. Plain
// Java, so it can be tested without a phone (ReleaseTextTest).
public final class ReleaseText {
    private ReleaseText() {
    }

    private static final Pattern HEADING = Pattern.compile("^\\s{0,3}#{1,6}(\\s.*)?$");
    private static final Pattern ITEM = Pattern.compile("^\\s*[-*+]\\s+(.*)$");
    private static final Pattern LINK = Pattern.compile("!?\\[([^\\]]*)\\]\\([^)\\s]*\\)");
    private static final Pattern RULE = Pattern.compile("^\\s*([-*_]\\s*){3,}$");

    // Whole lines from the start of the text, headings left out, as long as they fit into max
    // characters. A first line that is too long by itself is cut at a word. "" for no text.
    public static String summary(String markdown, int max) {
        if (markdown == null || max < 2) return "";
        StringBuilder out = new StringBuilder();
        for (String raw : markdown.replace("\r", "").split("\n")) {
            if (HEADING.matcher(raw).matches() || RULE.matcher(raw).matches()) continue;
            String line = plain(raw);
            if (line.isEmpty()) continue;
            int room = max - out.length() - (out.length() == 0 ? 0 : 1);
            if (line.length() > room) {
                if (out.length() == 0) out.append(cut(line, max));
                break;
            }
            if (out.length() > 0) out.append('\n');
            out.append(line);
        }
        return out.toString();
    }

    private static String plain(String line) {
        Matcher item = ITEM.matcher(line);
        String s = item.matches() ? "• " + item.group(1) : line;
        s = LINK.matcher(s).replaceAll("$1");
        return s.replace("**", "").replace("`", "").trim();
    }

    private static String cut(String line, int max) {
        int end = max - 1;
        int space = line.lastIndexOf(' ', end);
        if (space > max / 2) end = space;
        // Never between the two halves of one character
        else if (Character.isHighSurrogate(line.charAt(end - 1))) end--;
        return line.substring(0, end).trim() + "…";
    }
}
