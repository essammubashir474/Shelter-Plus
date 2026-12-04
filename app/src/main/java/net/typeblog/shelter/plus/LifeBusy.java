package net.typeblog.shelter.plus;

import android.Manifest;
import android.app.admin.DevicePolicyManager;
import android.content.ContentProviderOperation;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.CalendarContract;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

// Busy blocks (idea 55): the times of personal calendar events are copied into a calendar of its
// own inside the work profile, as "Busy" with no title, place or people, so the work calendar app
// on this phone shows when you are not free. Only start and end times cross; nothing leaves the
// phone, and the employer's calendar server does not see this calendar.
public final class LifeBusy {
    private LifeBusy() {
    }

    // ---- personal side ----
    public static final String PREF_DAYS = "life_busy_days";        // how far ahead (default 14)
    public static final String PREF_ALL_DAY = "life_busy_all_day";  // all-day events too (default no)
    public static final String PREF_LAST = "life_busy_last";        // when they were last copied
    public static final String PREF_AUTO = "life_busy_auto";        // copy again when the page opens
    // ---- work side ----
    static final String PREF_CALENDAR = "life_busy_calendar";       // id of our calendar here
    static final String PREF_WORK_LAST = "life_busy_work_last";

    private static final String ACCOUNT = "Shelter";
    private static final String NAME = "shelter_busy";
    static final int MAX = 1000;

    public static boolean canRead(Context context) {
        return context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    // Personal side: busy periods of the coming days, as [[start, end], ...] (ms), merged
    public static JSONArray readBlocks(Context context, int days, boolean allDay) throws JSONException {
        long from = Plus.startOfToday(), to = from + Math.max(1, Math.min(days, 60)) * 24L * 3600_000L;
        List<long[]> blocks = new ArrayList<>();
        Uri.Builder uri = CalendarContract.Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(uri, from);
        ContentUris.appendId(uri, to);
        try (Cursor c = context.getContentResolver().query(uri.build(),
                new String[]{CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
                        CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.AVAILABILITY},
                CalendarContract.Instances.VISIBLE + "=1", null, CalendarContract.Instances.BEGIN + " ASC")) {
            if (c != null) {
                while (c.moveToNext()) {
                    if (c.getInt(3) == CalendarContract.Events.AVAILABILITY_FREE) continue;
                    long begin = c.getLong(0), end = c.getLong(1);
                    if (c.getInt(2) != 0) {
                        if (!allDay) continue;
                        // All-day events are stored as UTC days: the same days here
                        begin = localDay(begin);
                        end = localDay(end);
                    }
                    if (end <= begin) continue;
                    blocks.add(new long[]{begin, end});
                }
            }
        }
        blocks.sort((a, b) -> Long.compare(a[0], b[0]));
        JSONArray out = new JSONArray();
        long[] current = null;
        for (long[] b : blocks) {
            if (current != null && b[0] <= current[1]) {
                current[1] = Math.max(current[1], b[1]);
                continue;
            }
            if (current != null) out.put(new JSONArray().put(current[0]).put(current[1]));
            if (out.length() >= MAX) break;
            current = b;
        }
        if (current != null && out.length() < MAX) out.put(new JSONArray().put(current[0]).put(current[1]));
        return out;
    }

    private static long localDay(long utcMidnight) {
        Calendar utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        utc.setTimeInMillis(utcMidnight);
        Calendar local = Calendar.getInstance();
        local.clear();
        local.set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH), 0, 0, 0);
        return local.getTimeInMillis();
    }

    // ---- work side ----

    public static long calendarId() {
        return Plus.store().getLong(PREF_CALENDAR, -1);
    }

    private static Uri asSync(Uri uri) {
        return uri.buildUpon()
                .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
                .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, ACCOUNT)
                .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
                .build();
    }

    private static boolean allowSelf(Context context) {
        DevicePolicyManager dpm = Plus.dpm(context);
        for (String p : new String[]{Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR}) {
            if (context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED) continue;
            try {
                dpm.setPermissionGrantState(Plus.admin(context), context.getPackageName(), p,
                        DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED);
            } catch (RuntimeException e) {
                DebugLog.e("Busy blocks: could not allow " + p, e);
            }
        }
        return context.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED
                && context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    // Our calendar in this profile, made if it is not there yet
    private static long ensureCalendar(Context context) {
        ContentResolver resolver = context.getContentResolver();
        try (Cursor c = resolver.query(CalendarContract.Calendars.CONTENT_URI,
                new String[]{CalendarContract.Calendars._ID},
                CalendarContract.Calendars.ACCOUNT_NAME + "=? AND " + CalendarContract.Calendars.ACCOUNT_TYPE + "=? AND "
                        + CalendarContract.Calendars.NAME + "=?",
                new String[]{ACCOUNT, CalendarContract.ACCOUNT_TYPE_LOCAL, NAME}, null)) {
            if (c != null && c.moveToFirst()) return c.getLong(0);
        }
        ContentValues v = new ContentValues();
        v.put(CalendarContract.Calendars.ACCOUNT_NAME, ACCOUNT);
        v.put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL);
        v.put(CalendarContract.Calendars.NAME, NAME);
        v.put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, context.getString(R.string.life_busy_calendar_name));
        v.put(CalendarContract.Calendars.CALENDAR_COLOR, 0xFF9E9E9E);
        v.put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_READ);
        v.put(CalendarContract.Calendars.OWNER_ACCOUNT, ACCOUNT);
        v.put(CalendarContract.Calendars.VISIBLE, 1);
        v.put(CalendarContract.Calendars.SYNC_EVENTS, 1);
        v.put(CalendarContract.Calendars.CALENDAR_TIME_ZONE, TimeZone.getDefault().getID());
        Uri made = resolver.insert(asSync(CalendarContract.Calendars.CONTENT_URI), v);
        return made == null ? -1 : ContentUris.parseId(made);
    }

    // Replace the busy times in our calendar with the given ones
    // One at a time: the page and a background copy (LifeJob) may both write
    static synchronized Bundle write(Context context, String json) {
        if (json == null) return PlusCommands.error("Missing argument: blocks");
        JSONArray blocks;
        try {
            blocks = new JSONArray(json);
        } catch (JSONException e) {
            return PlusCommands.error("blocks is not a JSON array: " + e.getMessage());
        }
        if (blocks.length() > MAX) return PlusCommands.error("At most " + MAX + " blocks");
        if (!allowSelf(context)) return PlusCommands.error(context.getString(R.string.life_busy_no_permission));
        ContentResolver resolver = context.getContentResolver();
        int written = 0;
        try {
            long id = ensureCalendar(context);
            if (id < 0) return PlusCommands.error(context.getString(R.string.life_busy_no_calendar));
            Plus.store().setLong(PREF_CALENDAR, id);
            ArrayList<ContentProviderOperation> ops = new ArrayList<>();
            ops.add(ContentProviderOperation.newDelete(asSync(CalendarContract.Events.CONTENT_URI))
                    .withSelection(CalendarContract.Events.CALENDAR_ID + "=?", new String[]{String.valueOf(id)})
                    .build());
            String title = context.getString(R.string.life_busy_event_title);
            for (int i = 0; i < blocks.length(); i++) {
                JSONArray b = blocks.optJSONArray(i);
                if (b == null) continue;
                long start = b.optLong(0), end = b.optLong(1);
                if (start <= 0 || end <= start) continue;
                ops.add(ContentProviderOperation.newInsert(asSync(CalendarContract.Events.CONTENT_URI))
                        .withValue(CalendarContract.Events.CALENDAR_ID, id)
                        .withValue(CalendarContract.Events.TITLE, title)
                        .withValue(CalendarContract.Events.DTSTART, start)
                        .withValue(CalendarContract.Events.DTEND, end)
                        .withValue(CalendarContract.Events.EVENT_TIMEZONE, "UTC")
                        .withValue(CalendarContract.Events.AVAILABILITY, CalendarContract.Events.AVAILABILITY_BUSY)
                        .withValue(CalendarContract.Events.HAS_ALARM, 0)
                        .build());
                written++;
                if (ops.size() >= 300) {
                    resolver.applyBatch(CalendarContract.AUTHORITY, ops);
                    ops.clear();
                }
            }
            if (!ops.isEmpty()) resolver.applyBatch(CalendarContract.AUTHORITY, ops);
        } catch (Exception e) {
            DebugLog.e("Busy blocks: writing failed", e);
            return PlusCommands.error(e.toString());
        }
        Plus.store().setLong(PREF_WORK_LAST, System.currentTimeMillis());
        DebugLog.d("Busy blocks: " + written + " written");
        Bundle r = PlusCommands.ok();
        r.putInt("count", written);
        return r;
    }

    // Remove our calendar, and with it every busy block
    static synchronized Bundle clear(Context context) {
        long id = calendarId();
        if (id >= 0) {
            if (!allowSelf(context)) return PlusCommands.error(context.getString(R.string.life_busy_no_permission));
            try {
                context.getContentResolver().delete(
                        asSync(ContentUris.withAppendedId(CalendarContract.Calendars.CONTENT_URI, id)), null, null);
            } catch (RuntimeException e) {
                DebugLog.e("Busy blocks: removing failed", e);
                return PlusCommands.error(e.toString());
            }
        }
        Plus.store().remove(PREF_CALENDAR);
        Plus.store().setLong(PREF_WORK_LAST, 0);
        return PlusCommands.ok();
    }

    static Bundle info(Context context) {
        Bundle r = PlusCommands.ok();
        long id = calendarId();
        int count = 0;
        if (id >= 0 && context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
            try (Cursor c = context.getContentResolver().query(CalendarContract.Events.CONTENT_URI,
                    new String[]{CalendarContract.Events._ID},
                    CalendarContract.Events.CALENDAR_ID + "=? AND " + CalendarContract.Events.DELETED + "=0",
                    new String[]{String.valueOf(id)}, null)) {
                if (c != null) count = c.getCount();
            } catch (RuntimeException e) {
                // Unknown
            }
        }
        r.putBoolean("on", id >= 0);
        r.putInt("count", count);
        r.putLong("last", Plus.store().getLong(PREF_WORK_LAST, 0));
        // A copy started by an automation app that is still waiting or running, and how the
        // last one went
        r.putBoolean("pending", LifeJob.pending(context, LifeJob.JOB_BUSY));
        r.putString("lastError", LifeJob.lastError(LifeJob.JOB_BUSY));
        return r;
    }
}
