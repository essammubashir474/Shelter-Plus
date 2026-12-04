package net.typeblog.shelterplus.switcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Collator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One screen of numbered steps that moves a user from the original Shelter to Shelter Plus:
 * save the list of work apps, back up, remove Shelter, install Shelter Plus, rebuild from the list.
 * Plain framework UI built in code (no AndroidX), because the app is built without gradle.
 */
public class MainActivity extends Activity {
    private static final String SHELTER = "net.typeblog.shelter";
    // SHA-256 of the Shelter Plus signing certificate (CN=Shelter Honor build), from
    // "apksigner verify --print-certs" on app-debug.apk and on the published
    // Shelter-Plus-1.9.1-honor7.apk (both signed with signing/shelter-release.jks)
    private static final String PLUS_CERT_SHA256 =
            "1b59f203f85aaa930f82648bb566c005e8cdf3a976794617247fac1f3b17b6bc";
    private static final String RELEASES_URL =
            "https://github.com/essammubashir474/Shelter-Plus/releases/latest";
    private static final String LIST_FILE = "shelter-work-apps.txt";
    // Shelter Plus finds package names anywhere in the file, so comments must not contain dotted words
    private static final String LIST_HEADER = "# Work apps saved by Shelter Plus Switcher";
    private static final int REQ_SAVE = 1;

    private static final int ST_NONE = 0, ST_ORIGINAL = 1, ST_PLUS = 2, ST_LEFTOVER = 3;
    private static final int BTN_PRIMARY = 0, BTN_SECONDARY = 1, BTN_DANGER = 2;

    private static final String K_TEXT = "list_text", K_NAMES = "list_names", K_COUNT = "list_count",
            K_WORK_ONLY = "list_work_only", K_SAVED = "list_saved", K_FILE = "list_file",
            K_SKIPPED = "list_skipped", K_BACKED_UP = "backed_up";

    private SharedPreferences prefs;
    private int status = ST_NONE;

    private LinearLayout statusCard;
    private TextView statusText;
    private final TextView[] badges = new TextView[6];
    private Button openShelter, saveList, shareList, removeShelter, getPlus, openPlus;
    private TextView listInfo, listNames, removeNote, plusNote;
    private CheckBox backedUp;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("switcher", MODE_PRIVATE);
        setContentView(buildUi());
        styleSystemBars();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Re-check every time: the user comes back from Shelter, the uninstaller, Settings or the browser
        status = detectStatus();
        render();
    }

    // ---------------------------------------------------------------- status

    private int detectStatus() {
        try {
            @SuppressWarnings("deprecation")
            int flags = Build.VERSION.SDK_INT >= 28
                    ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
            PackageInfo pi = getPackageManager().getPackageInfo(SHELTER, flags);
            return isPlus(pi) ? ST_PLUS : ST_ORIGINAL;
        } catch (PackageManager.NameNotFoundException e) {
            // Gone from the personal profile. If a work profile still holds Shelter, the package is
            // still on the device and Shelter Plus would fail to install.
            return shelterProfiles().isEmpty() ? ST_NONE : ST_LEFTOVER;
        }
    }

    @SuppressWarnings("deprecation")
    private static boolean isPlus(PackageInfo pi) {
        Signature[] sigs = null;
        if (Build.VERSION.SDK_INT >= 28) {
            SigningInfo si = pi.signingInfo;
            if (si != null) {
                sigs = si.hasMultipleSigners() ? si.getApkContentsSigners() : si.getSigningCertificateHistory();
            }
        } else {
            sigs = pi.signatures;
        }
        if (sigs == null) return false;
        for (Signature s : sigs) {
            if (PLUS_CERT_SHA256.equals(sha256(s.toByteArray()))) return true;
        }
        return false;
    }

    private static String sha256(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder b = new StringBuilder(d.length * 2);
            for (byte x : d) b.append(String.format("%02x", x & 0xff));
            return b.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private List<UserHandle> otherProfiles() {
        List<UserHandle> out = new ArrayList<>();
        LauncherApps la = getSystemService(LauncherApps.class);
        if (la == null) return out;
        UserHandle me = Process.myUserHandle();
        try {
            for (UserHandle u : la.getProfiles()) if (!u.equals(me)) out.add(u);
        } catch (RuntimeException ignored) {
        }
        return out;
    }

    // The profiles Shelter manages (Shelter is installed there as the profile owner)
    private List<UserHandle> shelterProfiles() {
        List<UserHandle> out = new ArrayList<>();
        LauncherApps la = getSystemService(LauncherApps.class);
        if (la == null) return out;
        for (UserHandle u : otherProfiles()) {
            try {
                if (la.isPackageEnabled(SHELTER, u)) out.add(u);
            } catch (RuntimeException ignored) {
            }
        }
        return out;
    }

    private boolean installedHere(String pkg) {
        try {
            getPackageManager().getApplicationInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- step 2: the list

    private void gatherAndSave() {
        List<UserHandle> profiles = shelterProfiles();
        if (profiles.isEmpty()) profiles = otherProfiles();
        if (profiles.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.step2_no_profile_title)
                    .setMessage(R.string.step2_no_profile_body)
                    .setPositiveButton(android.R.string.ok, null)
                    .setNeutralButton(R.string.step2_skip, (d, w) -> {
                        prefs.edit().putBoolean(K_SKIPPED, true).apply();
                        render();
                    })
                    .show();
            return;
        }

        LauncherApps la = getSystemService(LauncherApps.class);
        Map<String, String> apps = new LinkedHashMap<>();
        for (UserHandle u : profiles) {
            List<LauncherActivityInfo> list;
            try {
                list = la.getActivityList(null, u);
            } catch (RuntimeException e) {
                continue;
            }
            for (LauncherActivityInfo info : list) {
                String p = info.getComponentName().getPackageName();
                if (p.equals(SHELTER) || p.equals(getPackageName()) || apps.containsKey(p)) continue;
                CharSequence label = info.getLabel();
                apps.put(p, label == null || label.length() == 0 ? p : label.toString());
            }
        }

        if (apps.isEmpty()) {
            boolean paused = false;
            UserManager um = getSystemService(UserManager.class);
            for (UserHandle u : profiles) {
                try {
                    if (um != null && um.isQuietModeEnabled(u)) paused = true;
                } catch (RuntimeException ignored) {
                }
            }
            new AlertDialog.Builder(this)
                    .setTitle(R.string.step2_none_title)
                    .setMessage(paused ? R.string.step2_paused_body : R.string.step2_none_body)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }

        List<Map.Entry<String, String>> sorted = new ArrayList<>(apps.entrySet());
        Collator collator = Collator.getInstance();
        collator.setStrength(Collator.PRIMARY);
        sorted.sort((a, b) -> collator.compare(a.getValue(), b.getValue()));

        StringBuilder file = new StringBuilder(LIST_HEADER).append('\n');
        StringBuilder names = new StringBuilder();
        String tag = getString(R.string.step2_work_only_tag);
        int workOnly = 0;
        for (Map.Entry<String, String> e : sorted) {
            file.append(e.getKey()).append('\n');
            boolean here = installedHere(e.getKey());
            if (!here) workOnly++;
            if (names.length() > 0) names.append('\n');
            names.append("•  ").append(e.getValue());
            if (!here) names.append("  (").append(tag).append(')');
        }
        String text = file.toString();

        SharedPreferences.Editor ed = prefs.edit();
        // "Saved" always describes the list on screen: a different list has to be saved again
        if (!text.equals(prefs.getString(K_TEXT, ""))) ed.putBoolean(K_SAVED, false);
        ed.putString(K_TEXT, text)
                .putString(K_NAMES, names.toString())
                .putInt(K_COUNT, sorted.size())
                .putInt(K_WORK_ONLY, workOnly)
                .putBoolean(K_SKIPPED, false)
                .apply();
        render();

        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, LIST_FILE);
        if (Build.VERSION.SDK_INT >= 26) {
            // Start in Downloads where the picker supports it; ignored otherwise
            i.putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri(
                    "com.android.providers.downloads.documents", "downloads"));
        }
        try {
            startActivityForResult(i, REQ_SAVE);
        } catch (ActivityNotFoundException e) {
            toast(R.string.step2_no_picker);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_SAVE || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        String text = prefs.getString(K_TEXT, "");
        try {
            writeText(uri, text);
        } catch (Exception e) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.step2_title)
                    .setMessage(getString(R.string.step2_save_failed, String.valueOf(e.getMessage())))
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }
        prefs.edit().putBoolean(K_SAVED, true).putString(K_FILE, displayName(uri)).apply();
        toast(R.string.step2_saved_toast);
        render();
    }

    private void writeText(Uri uri, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        OutputStream os;
        try {
            os = getContentResolver().openOutputStream(uri, "wt");
        } catch (Exception e) {
            // Some providers don't know "truncate"; the file is new and empty anyway
            os = getContentResolver().openOutputStream(uri, "w");
        }
        if (os == null) throw new IOException("Can't open the file");
        try {
            os.write(bytes);
            os.flush();
        } finally {
            os.close();
        }
    }

    private String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.isEmpty()) return n;
            }
        } catch (Exception ignored) {
        }
        return LIST_FILE;
    }

    private void shareTheList() {
        String text = prefs.getString(K_TEXT, "");
        if (text.isEmpty()) return;
        Intent s = new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, text)
                .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.share_subject));
        start(Intent.createChooser(s, getString(R.string.step2_share)));
    }

    // ---------------------------------------------------------------- step 4: remove Shelter

    private void onRemoveClicked() {
        status = detectStatus();
        render();
        if (status == ST_LEFTOVER) {
            openAccountSettings();
            return;
        }
        // Never offer to uninstall Shelter Plus itself
        if (status != ST_ORIGINAL) return;
        new AlertDialog.Builder(this)
                .setTitle(R.string.step4_confirm_title)
                .setMessage(R.string.step4_confirm_body)
                .setPositiveButton(R.string.step4_confirm_yes, (d, w) -> {
                    if (detectStatus() == ST_ORIGINAL) {
                        start(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + SHELTER)));
                    }
                })
                .setNegativeButton(R.string.not_yet, null)
                .show();
    }

    private void openAccountSettings() {
        // The accounts page has the Work tab with "Remove work profile" on most phones
        try {
            startActivity(new Intent(Settings.ACTION_SYNC_SETTINGS));
        } catch (RuntimeException e) {
            start(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    // ---------------------------------------------------------------- actions

    private void launch(String pkg) {
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) toast(R.string.no_app);
        else start(i);
    }

    private void start(Intent i) {
        try {
            startActivity(i);
        } catch (ActivityNotFoundException | SecurityException e) {
            toast(R.string.no_app);
        }
    }

    private void toast(int res) {
        Toast.makeText(this, res, Toast.LENGTH_LONG).show();
    }

    // ---------------------------------------------------------------- UI state

    private void render() {
        boolean saved = prefs.getBoolean(K_SAVED, false);
        boolean skipped = prefs.getBoolean(K_SKIPPED, false);
        boolean listDone = saved || skipped;
        boolean backed = prefs.getBoolean(K_BACKED_UP, false);
        String text = prefs.getString(K_TEXT, "");
        int count = prefs.getInt(K_COUNT, 0);
        int workOnly = prefs.getInt(K_WORK_ONLY, 0);

        // Status line
        int msg, bg, fg = color(R.color.ink), stroke = 0;
        switch (status) {
            case ST_ORIGINAL:
                msg = R.string.status_original;
                bg = color(R.color.yolk);
                break;
            case ST_PLUS:
                msg = listDone ? R.string.status_plus_finish : R.string.status_plus;
                bg = color(R.color.mint);
                break;
            case ST_LEFTOVER:
                msg = R.string.status_leftover;
                bg = color(R.color.coral);
                break;
            default:
                msg = R.string.status_none;
                bg = color(R.color.card);
                fg = color(R.color.text);
                stroke = color(R.color.card_stroke);
                break;
        }
        statusText.setText(msg);
        statusText.setTextColor(fg);
        statusCard.setBackground(rounded(bg, dp(18), stroke));

        // 1. Unfreeze
        setBadge(0, false);
        enable(openShelter, status == ST_ORIGINAL);

        // 2. Save the list
        setBadge(1, listDone);
        if (!text.isEmpty()) {
            String info = saved
                    ? getResources().getQuantityString(R.plurals.step2_saved, count, count, prefs.getString(K_FILE, LIST_FILE))
                    : getResources().getQuantityString(R.plurals.step2_found, count, count);
            if (saved) info = "✓  " + info;
            if (workOnly > 0) {
                info += "\n" + getResources().getQuantityString(R.plurals.step2_work_only, workOnly, workOnly);
            }
            listInfo.setText(info);
            listInfo.setVisibility(View.VISIBLE);
            listNames.setText(prefs.getString(K_NAMES, ""));
            listNames.setVisibility(View.VISIBLE);
        } else if (skipped) {
            listInfo.setText(R.string.step2_skipped);
            listInfo.setVisibility(View.VISIBLE);
            listNames.setVisibility(View.GONE);
        } else {
            listInfo.setVisibility(View.GONE);
            listNames.setVisibility(View.GONE);
        }
        enable(shareList, !text.isEmpty());

        // 3. Back up
        setBadge(2, backed);
        if (backedUp.isChecked() != backed) backedUp.setChecked(backed);

        // 4. Remove the original
        boolean gone = status == ST_NONE || status == ST_PLUS;
        boolean ready = listDone && backed;
        setBadge(3, gone);
        removeShelter.setText(status == ST_LEFTOVER ? R.string.step4_settings : R.string.step4_button);
        enable(removeShelter, (status == ST_ORIGINAL || status == ST_LEFTOVER) && ready);
        StringBuilder note = new StringBuilder();
        if (gone) {
            note.append(getString(R.string.step4_done));
        } else {
            if (status == ST_LEFTOVER) note.append(getString(R.string.step4_leftover));
            if (!ready) {
                if (note.length() > 0) note.append("\n\n");
                note.append(getString(R.string.step4_locked));
            }
        }
        removeNote.setText(note);
        removeNote.setVisibility(note.length() > 0 ? View.VISIBLE : View.GONE);

        // 5. Install Shelter Plus
        setBadge(4, status == ST_PLUS);
        if (status == ST_ORIGINAL || status == ST_LEFTOVER) {
            plusNote.setText(R.string.step5_wait);
            plusNote.setVisibility(View.VISIBLE);
        } else if (status == ST_PLUS) {
            plusNote.setText(R.string.step5_done);
            plusNote.setVisibility(View.VISIBLE);
        } else {
            plusNote.setVisibility(View.GONE);
        }

        // 6. Rebuild
        setBadge(5, false);
        enable(openPlus, status == ST_PLUS);
    }

    private void setBadge(int index, boolean done) {
        TextView b = badges[index];
        b.setText(done ? "✓" : String.valueOf(index + 1));
        b.setTextColor(color(done ? R.color.on_accent : R.color.badge_text));
        GradientDrawable o = new GradientDrawable();
        o.setShape(GradientDrawable.OVAL);
        o.setColor(color(done ? R.color.accent : R.color.badge_bg));
        b.setBackground(o);
        b.setContentDescription(getString(done ? R.string.step_done_desc : R.string.step_desc, index + 1));
    }

    private static void enable(Button b, boolean on) {
        b.setEnabled(on);
        b.setAlpha(on ? 1f : 0.4f);
    }

    // ---------------------------------------------------------------- UI building

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(color(R.color.bg));
        // targetSdk 35 is edge-to-edge on Android 15+: keep the content clear of the system bars
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            applySystemBarPadding(v, insets);
            return insets;
        });

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(16), dp(16), dp(28));
        scroll.addView(col, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        col.addView(header());

        statusCard = new LinearLayout(this);
        statusCard.setPadding(dp(18), dp(14), dp(18), dp(14));
        statusText = new TextView(this);
        statusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        statusText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        statusText.setLineSpacing(0, 1.12f);
        statusCard.addView(statusText);
        col.addView(statusCard, margins(0, 12, 0, 0));

        col.addView(body(getText(R.string.intro)), margins(4, 14, 4, 2));

        // 1. Unfreeze
        LinearLayout s1 = step(col, 0, R.string.step1_title, R.string.step1_body);
        openShelter = button(R.string.step1_button, BTN_PRIMARY);
        openShelter.setOnClickListener(v -> launch(SHELTER));
        addButtons(s1, openShelter);

        // 2. Save the list
        LinearLayout s2 = step(col, 1, R.string.step2_title, R.string.step2_body);
        listInfo = note();
        listInfo.setTextColor(color(R.color.text));
        listInfo.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        s2.addView(listInfo, margins(0, 12, 0, 0));
        listNames = note();
        listNames.setLineSpacing(0, 1.2f);
        s2.addView(listNames, margins(0, 8, 0, 0));
        saveList = button(R.string.step2_save, BTN_PRIMARY);
        saveList.setOnClickListener(v -> gatherAndSave());
        shareList = button(R.string.step2_share, BTN_SECONDARY);
        shareList.setOnClickListener(v -> shareTheList());
        addButtons(s2, saveList, shareList);

        // 3. Back up
        LinearLayout s3 = step(col, 2, R.string.step3_title, R.string.step3_body);
        backedUp = new CheckBox(this);
        backedUp.setText(R.string.step3_check);
        backedUp.setTextColor(color(R.color.text));
        backedUp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        backedUp.setChecked(prefs.getBoolean(K_BACKED_UP, false));
        backedUp.setOnCheckedChangeListener((b, checked) -> {
            prefs.edit().putBoolean(K_BACKED_UP, checked).apply();
            render();
        });
        s3.addView(backedUp, margins(-4, 10, 0, 0));

        // 4. Remove the original
        LinearLayout s4 = step(col, 3, R.string.step4_title, R.string.step4_body);
        removeShelter = button(R.string.step4_button, BTN_DANGER);
        removeShelter.setOnClickListener(v -> onRemoveClicked());
        addButtons(s4, removeShelter);
        removeNote = note();
        s4.addView(removeNote, margins(0, 12, 0, 0));

        // 5. Install Shelter Plus
        LinearLayout s5 = step(col, 4, R.string.step5_title, R.string.step5_body);
        getPlus = button(R.string.step5_button, BTN_PRIMARY);
        getPlus.setOnClickListener(v -> start(new Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES_URL))));
        addButtons(s5, getPlus);
        plusNote = note();
        s5.addView(plusNote, margins(0, 12, 0, 0));

        // 6. Rebuild
        LinearLayout s6 = step(col, 5, R.string.step6_title, R.string.step6_body);
        openPlus = button(R.string.step6_button, BTN_PRIMARY);
        openPlus.setOnClickListener(v -> launch(SHELTER));
        addButtons(s6, openPlus);

        TextView footer = note();
        footer.setText(R.string.footer);
        footer.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(footer, margins(8, 22, 8, 0));
        return scroll;
    }

    @SuppressWarnings("deprecation")
    private static void applySystemBarPadding(View v, WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= 30) {
            Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(i.left, i.top, i.right, i.bottom);
        } else {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
        }
    }

    @SuppressWarnings("deprecation")
    private void styleSystemBars() {
        Window w = getWindow();
        boolean light = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                != Configuration.UI_MODE_NIGHT_YES;
        if (Build.VERSION.SDK_INT < 35) {
            // Android 15+ draws the bars transparent over our background instead
            w.setStatusBarColor(color(R.color.bg));
            if (Build.VERSION.SDK_INT >= 26) w.setNavigationBarColor(color(R.color.bg));
        }
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                c.setSystemBarsAppearance(light ? mask : 0, mask);
            }
        } else {
            View d = w.getDecorView();
            int lightFlags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | (Build.VERSION.SDK_INT >= 26 ? View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0);
            int f = d.getSystemUiVisibility();
            d.setSystemUiVisibility(light ? (f | lightFlags) : (f & ~lightFlags));
        }
    }

    private View header() {
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(dp(18), dp(18), dp(18), dp(18));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{color(R.color.teal), color(R.color.deep_teal)});
        g.setCornerRadius(dp(24));
        h.setBackground(g);

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.mipmap.ic_launcher);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(16));
            }
        });
        icon.setClipToOutline(true);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        h.addView(icon, new LinearLayout.LayoutParams(dp(58), dp(58)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        texts.addView(title);
        TextView sub = new TextView(this);
        sub.setText(R.string.header_subtitle);
        sub.setTextColor(color(R.color.mist));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        sub.setLineSpacing(0, 1.1f);
        texts.addView(sub, margins(0, 4, 0, 0));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.setMarginStart(dp(16));
        h.addView(texts, tl);
        return h;
    }

    private LinearLayout step(LinearLayout col, int index, int titleRes, int bodyRes) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(18));
        card.setBackground(rounded(color(R.color.card), dp(20), color(R.color.card_stroke)));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView badge = new TextView(this);
        badge.setGravity(Gravity.CENTER);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(badge, new LinearLayout.LayoutParams(dp(32), dp(32)));
        TextView title = new TextView(this);
        title.setText(titleRes);
        title.setTextColor(color(R.color.text));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.setMarginStart(dp(12));
        head.addView(title, tl);
        card.addView(head);

        card.addView(body(getText(bodyRes)), margins(0, 10, 0, 0));
        col.addView(card, margins(0, 12, 0, 0));
        badges[index] = badge;
        return card;
    }

    private TextView body(CharSequence text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(color(R.color.text_soft));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    private TextView note() {
        TextView t = new TextView(this);
        t.setTextColor(color(R.color.text_soft));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setLineSpacing(0, 1.12f);
        return t;
    }

    private Button button(int textRes, int kind) {
        Button b = new Button(this);
        b.setText(textRes);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setStateListAnimator(null);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(46));
        b.setMinimumHeight(dp(46));
        b.setPadding(dp(20), dp(10), dp(20), dp(10));

        int accent = color(R.color.accent);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(23));
        int fg, ripple;
        switch (kind) {
            case BTN_SECONDARY:
                shape.setColor(Color.TRANSPARENT);
                shape.setStroke(dp(1.5f), accent);
                fg = accent;
                ripple = (accent & 0x00ffffff) | 0x33000000;
                break;
            case BTN_DANGER:
                shape.setColor(color(R.color.coral));
                fg = color(R.color.ink);
                ripple = 0x33000000;
                break;
            default:
                shape.setColor(accent);
                fg = color(R.color.on_accent);
                ripple = 0x40ffffff;
                break;
        }
        GradientDrawable mask = new GradientDrawable();
        mask.setCornerRadius(dp(23));
        mask.setColor(Color.WHITE);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple), shape, mask));
        b.setTextColor(fg);
        return b;
    }

    private void addButtons(LinearLayout card, Button... buttons) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < buttons.length; i++) {
            LinearLayout.LayoutParams lp = buttons.length > 1
                    ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.setMarginStart(dp(10));
            row.addView(buttons[i], lp);
        }
        card.addView(row, margins(0, 14, 0, 0));
    }

    private GradientDrawable rounded(int fill, int radius, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radius);
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    private LinearLayout.LayoutParams margins(int l, int t, int r, int b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(l), dp(t), dp(r), dp(b));
        return lp;
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private int color(int res) {
        return getColor(res);
    }
}
