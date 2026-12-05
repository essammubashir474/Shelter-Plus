package net.typeblog.shelter.ui;

import android.os.Bundle;

import androidx.core.text.BidiFormatter;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatNet;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.DateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

// Android's own record of which names work apps looked up and which servers they connected to
// (idea 38 of list 3). Shown from what Shelter has saved; new batches are fetched in the
// background each time the page opens.
public class NetActivityPage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.netx_activity_title;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_network;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_history;
    }

    // The two lists are open; clearing the log is listed under "More on this page"
    @Override
    protected int[] openSections() {
        return new int[]{R.string.netx_activity_by_app, R.string.netx_activity_latest};
    }

    // How many entries of a list the page itself shows; the list's own screen shows them all
    private static final int ON_PAGE = 5;

    private boolean mFetching = false, mFetched = false;
    private String mFilter = null;   // one app only, or all

    @Override
    protected void build(PreferenceScreen screen) {
        HeroPreference hero = hero(screen, R.string.netx_activity_lead, R.string.netx_activity_intro);
        Bundle a = work(FeatNet.ACTIVITY, args("fetch", false, "limit", 150, "package", mFilter == null ? "" : mFilter));
        if (a == null || !a.getBoolean("ok")) {
            hero.status(getString(R.string.plus_work_unreachable_short), HeroPreference.TONE_ALERT);
            text(screen, getString(R.string.plus_work_unreachable));
            return;
        }
        if (!a.getBoolean("supported")) {
            hero.status(getString(R.string.plus_needs_android, "12"), HeroPreference.TONE_WARN);
            text(screen, getString(R.string.netx_needs_android, 12));
            return;
        }
        long fetched = a.getLong("fetched");
        boolean on = a.getBoolean("on");
        DateFormat df = clockFormat(requireContext(), "yMd", false);
        hero.status(getString(on ? R.string.netx_activity_status_on_short : R.string.netx_activity_status_off_short),
                on ? HeroPreference.TONE_NORMAL : HeroPreference.TONE_WARN);
        // When Android last handed over its record: the state of the fetch row
        String fetchState = mFetching ? getString(R.string.netx_activity_fetching) : fetched > 0
                ? getString(R.string.netx_activity_fetched, df.format(new Date(fetched))) : getString(R.string.netx_activity_never);
        if (on) {
            Preference fetchRow = item(screen, R.string.netx_activity_fetch, R.string.netx_activity_fetch_desc,
                    R.drawable.ic_p_update, this::fetch);
            fetchRow.setSummary(fetchState);
            details(fetchRow, R.string.netx_activity_fetch_desc);
        } else {
            // Recording is off: the way to start it, right at the top (the same question as on
            // the More network controls page)
            item(screen, R.string.netx_activity_start, R.string.netx_activity_on_desc, R.string.netx_activity_on_desc_short,
                    R.drawable.ic_p_history, () -> confirm(getString(R.string.netx_activity_on),
                            getString(R.string.netx_activity_confirm), getString(R.string.netx_activity_start), () -> {
                                work(FeatNet.ACTIVITY_ON, args("on", true));
                                refresh();
                            }));
            note(screen, fetchState);
        }

        Map<String, String> labels = new HashMap<>();
        try {
            JSONArray apps = new JSONArray(a.getString("apps", "[]"));
            if (mFilter != null) {
                item(screen, getString(R.string.netx_activity_all_apps), null, R.drawable.ic_p_apps, () -> {
                    mFilter = null;
                    refresh();
                });
            }
            PreferenceCategory byApp = apps.length() > 0 && mFilter == null ? section(screen, R.string.netx_activity_by_app) : null;
            int appLimit = mOnly == R.string.netx_activity_by_app ? Integer.MAX_VALUE : ON_PAGE;
            int appsShown = 0;
            for (int i = 0; i < apps.length(); i++) {
                JSONObject app = apps.getJSONObject(i);
                String pkg = app.optString("package");
                String label = app.optString("label", pkg);
                labels.put(pkg, label);
                if (byApp == null || appsShown >= appLimit) continue;
                appsShown++;
                JSONArray hosts = app.optJSONArray("hosts");
                JSONArray counts = app.optJSONArray("hostCounts");
                java.util.List<String> top = new java.util.ArrayList<>();
                for (int k = 0; hosts != null && k < hosts.length() && k < 3; k++) top.add(hosts.optString(k));
                int lookups = app.optInt("lookups"), connections = app.optInt("connections");
                String summary = ShortText.join(requireContext(), java.util.Arrays.asList(
                        getResources().getQuantityString(R.plurals.netx_activity_lookups, lookups, lookups),
                        getResources().getQuantityString(R.plurals.netx_activity_connections, connections, connections)))
                        + (top.isEmpty() ? "" : "\n" + ShortText.join(requireContext(), top));
                item(byApp, label, summary, 0, () -> showHosts(label, pkg, hosts, counts));
            }
            if (byApp != null && apps.length() > appsShown) {
                item(byApp, getResources().getQuantityString(R.plurals.plus_show_all_n, apps.length(), apps.length()), null,
                        R.drawable.ic_p_list, () -> openSection(R.string.netx_activity_by_app));
            }

            PreferenceCategory latest = section(screen, R.string.netx_activity_latest);
            JSONArray events = new JSONArray(a.getString("events", "[]"));
            DateFormat tf = clockFormat(requireContext(), "", true);
            // One app's entries, and the list's own screen, show them all
            int limit = mFilter != null || mOnly == R.string.netx_activity_latest ? Integer.MAX_VALUE : ON_PAGE;
            for (int i = 0; i < events.length() && i < limit; i++) {
                JSONObject e = events.getJSONObject(i);
                boolean dns = "dns".equals(e.optString("kind"));
                String host = e.optString("host");
                // An IPv6 address in brackets, so the port stays readable ("[::1]:443")
                String address = e.optString("address");
                if (address.contains(":")) address = "[" + address + "]";
                String title = dns ? host : (host.isEmpty() ? "" : host + "  ") + address + ":" + e.optInt("port");
                String label = labels.get(e.optString("package"));
                // Each part kept whole in its own direction, so a right-to-left language does not
                // tear the time ("4:22 PM") apart from its PM sign
                BidiFormatter bidi = BidiFormatter.getInstance();
                String summary = bidi.unicodeWrap(label != null ? label : e.optString("package")) + "  ·  "
                        + getString(dns ? (e.optBoolean("unanswered") ? R.string.netx_activity_kind_dns_none
                        : R.string.netx_activity_kind_dns) : R.string.netx_activity_kind_connect)
                        + "  ·  " + bidi.unicodeWrap(tf.format(new Date(e.optLong("time"))));
                item(latest, title, summary, 0, null);
            }
            if (events.length() > limit) {
                item(latest, getResources().getQuantityString(R.plurals.plus_show_all_n, events.length(), events.length()),
                        null, R.drawable.ic_p_list, () -> openSection(R.string.netx_activity_latest));
            }
            if (events.length() == 0) {
                text(latest, getString(on ? R.string.netx_activity_empty : R.string.netx_activity_empty_off));
            }
        } catch (JSONException e) {
            text(screen, e.toString());
        }

        if (a.getInt("count") > 0) {
            PreferenceCategory manage = section(screen, R.string.netx_activity_manage);
            item(manage, R.string.netx_activity_clear, R.string.netx_activity_clear_desc, R.drawable.ic_p_delete,
                    () -> confirmDanger(getString(R.string.netx_activity_clear), getString(R.string.netx_activity_clear_confirm),
                            getString(R.string.netx_activity_clear), () -> {
                                work(FeatNet.ACTIVITY_CLEAR, null);
                                refresh();
                            }));
        }

        // Fetch what Android has ready, once, without holding up the page
        if (!mFetched && a.getBoolean("on")) fetch();
    }

    private void showHosts(String label, String pkg, JSONArray hosts, JSONArray counts) {
        StringBuilder b = new StringBuilder();
        for (int k = 0; hosts != null && k < hosts.length(); k++) {
            b.append(hosts.optString(k));
            if (counts != null) b.append("  (").append(counts.optInt(k)).append(")");
            b.append("\n");
        }
        if (b.length() == 0) b.append(getString(R.string.netx_activity_empty));
        new androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setTitle(label)
                .setMessage(b.toString().trim())
                .setPositiveButton(android.R.string.ok, null)
                .setNeutralButton(R.string.netx_activity_only_this, (d, w) -> {
                    mFilter = pkg;
                    refresh();
                })
                .show();
    }

    private void fetch() {
        if (mFetching) return;
        mFetching = true;
        mFetched = true;
        new Thread(() -> {
            Bundle r = workQuiet(FeatNet.ACTIVITY, args("fetch", true, "limit", 1));
            android.app.Activity activity = getActivity();
            if (activity == null) return;
            activity.runOnUiThread(() -> {
                mFetching = false;
                if (!isAdded()) return;
                if (r != null && r.getInt("newEntries") > 0) {
                    toast(getResources().getQuantityString(R.plurals.netx_activity_new, r.getInt("newEntries"),
                            r.getInt("newEntries")));
                }
                refresh();
            });
        }, "NetActivityPage").start();
    }
}
