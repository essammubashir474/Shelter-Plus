package net.typeblog.shelter.ui;

import android.os.Bundle;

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

    private boolean mFetching = false, mFetched = false;
    private String mFilter = null;   // one app only, or all

    @Override
    protected void build(PreferenceScreen screen) {
        Bundle a = work(FeatNet.ACTIVITY, args("fetch", false, "limit", 150, "package", mFilter == null ? "" : mFilter));
        if (a == null || !a.getBoolean("ok")) {
            text(screen, getString(R.string.plus_work_unreachable));
            return;
        }
        if (!a.getBoolean("supported")) {
            text(screen, getString(R.string.netx_needs_android, 12));
            return;
        }
        long fetched = a.getLong("fetched");
        DateFormat df = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);
        String status = getString(a.getBoolean("on") ? R.string.netx_activity_status_on : R.string.netx_activity_status_off)
                + "\n" + (mFetching ? getString(R.string.netx_activity_fetching) : fetched > 0
                ? getString(R.string.netx_activity_fetched, df.format(new Date(fetched))) : getString(R.string.netx_activity_never));
        text(screen, getString(R.string.netx_activity_intro) + "\n\n" + status);
        if (a.getBoolean("on")) {
            item(screen, R.string.netx_activity_fetch, R.string.netx_activity_fetch_desc, R.drawable.ic_p_update, this::fetch);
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
            for (int i = 0; i < apps.length(); i++) {
                JSONObject app = apps.getJSONObject(i);
                String pkg = app.optString("package");
                String label = app.optString("label", pkg);
                labels.put(pkg, label);
                if (byApp == null) continue;
                JSONArray hosts = app.optJSONArray("hosts");
                JSONArray counts = app.optJSONArray("hostCounts");
                StringBuilder top = new StringBuilder();
                for (int k = 0; hosts != null && k < hosts.length() && k < 3; k++) {
                    if (k > 0) top.append(", ");
                    top.append(hosts.optString(k));
                }
                int lookups = app.optInt("lookups"), connections = app.optInt("connections");
                String summary = getResources().getQuantityString(R.plurals.netx_activity_lookups, lookups, lookups)
                        + ", " + getResources().getQuantityString(R.plurals.netx_activity_connections, connections, connections)
                        + (top.length() > 0 ? "\n" + top : "");
                item(byApp, label, summary, 0, () -> showHosts(label, pkg, hosts, counts));
            }

            PreferenceCategory latest = section(screen, R.string.netx_activity_latest);
            JSONArray events = new JSONArray(a.getString("events", "[]"));
            DateFormat tf = DateFormat.getTimeInstance(DateFormat.MEDIUM);
            for (int i = 0; i < events.length(); i++) {
                JSONObject e = events.getJSONObject(i);
                boolean dns = "dns".equals(e.optString("kind"));
                String host = e.optString("host");
                // An IPv6 address in brackets, so the port stays readable ("[::1]:443")
                String address = e.optString("address");
                if (address.contains(":")) address = "[" + address + "]";
                String title = dns ? host : (host.isEmpty() ? "" : host + "  ") + address + ":" + e.optInt("port");
                String label = labels.get(e.optString("package"));
                String summary = (label != null ? label : e.optString("package")) + "  ·  "
                        + getString(dns ? (e.optBoolean("unanswered") ? R.string.netx_activity_kind_dns_none
                        : R.string.netx_activity_kind_dns) : R.string.netx_activity_kind_connect)
                        + "  ·  " + tf.format(new Date(e.optLong("time")));
                item(latest, title, summary, 0, null);
            }
            if (events.length() == 0) text(latest, getString(R.string.netx_activity_empty));
        } catch (JSONException e) {
            text(screen, e.toString());
        }

        if (a.getInt("count") > 0) {
            PreferenceCategory manage = section(screen, R.string.netx_activity_manage);
            item(manage, R.string.netx_activity_clear, R.string.netx_activity_clear_desc, R.drawable.ic_p_delete,
                    () -> confirm(getString(R.string.netx_activity_clear), getString(R.string.netx_activity_clear_confirm),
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
