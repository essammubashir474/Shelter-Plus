package net.typeblog.shelter.ui;

import android.os.Bundle;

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

    private boolean mOnlyBlocked = false;

    @Override
    protected void build(PreferenceScreen screen) {
        Bundle log = work(PlusCommands.NET_LOG, null);
        if (log == null || !log.getBoolean("ok")) return;
        text(screen, getString(log.getBoolean("running") ? R.string.netlog_intro : R.string.netlog_not_running,
                log.getLong("blockedCount"), log.getLong("allowedCount")));
        toggle(screen, R.string.netlog_only_blocked, 0, R.drawable.ic_p_dns, mOnlyBlocked, v -> {
            mOnlyBlocked = v;
            refresh();
            return true;
        });

        Set<String> allow = new HashSet<>(Arrays.asList(log.getStringArray("allow") == null ? new String[0] : log.getStringArray("allow")));
        Set<String> block = new HashSet<>(Arrays.asList(log.getStringArray("block") == null ? new String[0] : log.getStringArray("block")));
        if (!allow.isEmpty() || !block.isEmpty()) {
            PreferenceCategory rules = section(screen, R.string.netlog_exceptions);
            for (String d : allow) item(rules, d, getString(R.string.netlog_allowed_always), R.drawable.ic_p_unfreeze, () -> rule(d));
            for (String d : block) item(rules, d, getString(R.string.netlog_blocked_always), R.drawable.ic_p_freeze, () -> rule(d));
        }

        PreferenceCategory recent = section(screen, R.string.netlog_recent);
        ArrayList<String> apps = log.getStringArrayList("apps"), domains = log.getStringArrayList("domains");
        // Where SafeSearch sent a lookup ("" for none)
        ArrayList<String> notes = log.getStringArrayList("notes");
        long[] times = log.getLongArray("times");
        boolean[] blocked = log.getBooleanArray("blocked");
        DateFormat tf = DateFormat.getTimeInstance(DateFormat.MEDIUM);
        int shown = 0;
        if (apps != null && domains != null && times != null && blocked != null) {
            for (int i = 0; i < domains.size() && shown < 150; i++) {
                if (mOnlyBlocked && !blocked[i]) continue;
                final String d = domains.get(i);
                String note = notes != null && i < notes.size() ? notes.get(i) : "";
                item(recent, (blocked[i] ? "⛔ " : "") + d,
                        apps.get(i) + "  ·  " + tf.format(new Date(times[i]))
                                + (note.isEmpty() ? "" : "\n" + getString(R.string.netx_log_safe, note)),
                        0, () -> rule(d));
                shown++;
            }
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
