package net.typeblog.shelter.ui;

import android.os.Bundle;

import androidx.core.text.BidiFormatter;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.PlusCommands;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.Set;

// What the ad and tracker filter saw (feature 71), with exceptions per domain
public class NetworkLogPage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.netlog_title;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_network;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_dns;
    }

    // The latest lookups are open; the exceptions are listed under "More on this page"
    @Override
    protected int[] openSections() {
        return new int[]{R.string.netlog_recent};
    }

    @Override
    protected CharSequence sectionStatus(int section, PreferenceCategory category) {
        if (section == R.string.netlog_exceptions && mExceptions > 0) {
            return getResources().getQuantityString(R.plurals.netlog_exceptions_status_n, mExceptions, mExceptions);
        }
        return null;
    }

    // How many lookups the page itself shows; the list's own screen shows them all
    private static final int ON_PAGE = 5, MAX = 150;

    // "Only show what was blocked", kept in the arguments of the list's own screen
    private static final String ARG_ONLY_BLOCKED = "netlog_only_blocked";

    private Boolean mOnlyBlocked = null;
    private int mExceptions = 0;

    // The latest lookups on their own screen, with the whole list and the same filter. Coming
    // back rebuilds this page, so a rule added there shows here too.
    private void openRecent() {
        if (!(getActivity() instanceof SettingsActivity)) return;
        NetworkLogPage page = new NetworkLogPage();
        Bundle args = new Bundle();
        args.putBoolean(ARG_ONLY_BLOCKED, mOnlyBlocked != null && mOnlyBlocked);
        page.setArguments(args);
        openSection(page, R.string.netlog_recent);
    }

    @Override
    protected void build(PreferenceScreen screen) {
        if (mOnlyBlocked == null) {
            mOnlyBlocked = getArguments() != null && getArguments().getBoolean(ARG_ONLY_BLOCKED, false);
        }
        Bundle log = work(PlusCommands.NET_LOG, null);
        if (log == null || !log.getBoolean("ok")) {
            text(screen, getString(R.string.plus_work_unreachable));
            return;
        }
        // The counts are what the page is about: they are the sentence at the top
        hero(screen, getString(log.getBoolean("running") ? R.string.netlog_intro : R.string.netlog_not_running,
                log.getLong("blockedCount"), log.getLong("allowedCount")), null);

        Set<String> allow = new HashSet<>(Arrays.asList(log.getStringArray("allow") == null ? new String[0] : log.getStringArray("allow")));
        Set<String> block = new HashSet<>(Arrays.asList(log.getStringArray("block") == null ? new String[0] : log.getStringArray("block")));
        mExceptions = allow.size() + block.size();
        if (!allow.isEmpty() || !block.isEmpty()) {
            PreferenceCategory rules = section(screen, R.string.netlog_exceptions);
            for (String d : allow) item(rules, d, getString(R.string.netlog_allowed_always), R.drawable.ic_p_unfreeze, () -> rule(d));
            for (String d : block) item(rules, d, getString(R.string.netlog_blocked_always), R.drawable.ic_p_freeze, () -> rule(d));
        }

        PreferenceCategory recent = section(screen, R.string.netlog_recent);
        // In the section, so it is also on the list's own screen
        toggle(recent, R.string.netlog_only_blocked, 0, R.drawable.ic_p_visibility, mOnlyBlocked, v -> {
            mOnlyBlocked = v;
            refresh();
            return true;
        });
        ArrayList<String> apps = log.getStringArrayList("apps"), domains = log.getStringArrayList("domains");
        // Where SafeSearch sent a lookup ("" for none)
        ArrayList<String> notes = log.getStringArrayList("notes");
        long[] times = log.getLongArray("times");
        boolean[] blocked = log.getBooleanArray("blocked");
        DateFormat tf = clockFormat(requireContext(), "", true);
        // "Blocked" or "Allowed" in words only where this language has them; the sign says it too
        boolean stateWords = ShortText.translated(requireContext(), R.string.netlog_state_blocked);
        int limit = mOnly == R.string.netlog_recent ? MAX : ON_PAGE;
        int shown = 0, found = 0;
        if (apps != null && domains != null && times != null && blocked != null) {
            for (int i = 0; i < domains.size() && found < MAX; i++) {
                if (mOnlyBlocked && !blocked[i]) continue;
                found++;
                if (shown >= limit) continue;
                final String d = domains.get(i);
                String note = notes != null && i < notes.size() ? notes.get(i) : "";
                // Blocked or let through: a sign, and the same in words for screen readers
                String state = stateWords
                        ? getString(blocked[i] ? R.string.netlog_state_blocked : R.string.netlog_state_allowed) + "  ·  "
                        : "";
                // The app and the time each kept whole in their own direction, so a right-to-left
                // language does not tear the time ("4:22 PM") apart from its PM sign
                BidiFormatter bidi = BidiFormatter.getInstance();
                Preference row = item(recent, d, state + bidi.unicodeWrap(apps.get(i)) + "  ·  "
                                + bidi.unicodeWrap(tf.format(new Date(times[i])))
                                + (note.isEmpty() ? "" : "\n" + getString(R.string.netx_log_safe, note)),
                        0, () -> rule(d));
                // Let through: a clear check mark, not a faded one
                mark(row, blocked[i] ? MARK_WARN : MARK_OK);
                shown++;
            }
        }
        if (found > shown) {
            item(recent, getResources().getQuantityString(R.plurals.plus_show_all_n, found, found), null,
                    R.drawable.ic_p_list, this::openRecent);
        }
        if (shown == 0) text(recent, getString(R.string.netlog_empty));
    }

    private void rule(String domain) {
        String[] options = {getString(R.string.netlog_rule_allow), getString(R.string.netlog_rule_block),
                getString(R.string.netlog_rule_clear)};
        String[] values = {"allow", "block", "clear"};
        // Letting a domain through, or no longer blocking one, needs the owner while a kids mode
        // is on: the work side refuses it (kidsLocked), then Shelter asks for the phone's lock and
        // sends it again on the owner's behalf. Nothing changes if the lock is not passed.
        chooseOne(domain, options, -1, which ->
                asOwner(PlusCommands.NET_RULE, args("domain", domain, "rule", values[which]), r -> refresh()));
    }
}
