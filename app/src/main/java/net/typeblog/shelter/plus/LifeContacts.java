package net.typeblog.shelter.plus;

import android.Manifest;
import android.app.admin.DevicePolicyManager;
import android.content.ContentProviderOperation;
import android.content.ContentProviderResult;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.provider.ContactsContract.CommonDataKinds.Email;
import android.provider.ContactsContract.CommonDataKinds.GroupMembership;
import android.provider.ContactsContract.CommonDataKinds.Organization;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.ContactsContract.CommonDataKinds.StructuredName;

import net.typeblog.shelter.util.DebugLog;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Contact bridge (idea 54): personal contacts the user picks (one by one, or whole labels) are
// copied into a plain address book inside the work profile, so a second WhatsApp shows names
// without ever seeing the whole personal address book. Nothing leaves the phone.
//
// Personal side: reads only the chosen contacts (READ_CONTACTS, asked for when the user starts).
// Work side: Shelter, the profile owner, allows itself to write contacts and keeps a list of the
// copies it made, so it only ever changes or removes its own copies.
public final class LifeContacts {
    private LifeContacts() {
    }

    // ---- personal side ----
    public static final String PREF_KEYS = "life_contacts_keys";      // lookup keys of the people chosen
    public static final String PREF_GROUPS = "life_contacts_groups";  // ids of the labels chosen
    public static final String PREF_LAST = "life_contacts_last";      // when they were last copied
    public static final String PREF_AUTO = "life_contacts_auto";      // copy again when the page opens
    // ---- work side ----
    static final String PREF_MAP = "life_contacts_map";               // lookup key -> raw contact id here
    static final String PREF_WORK_LAST = "life_contacts_work_last";

    static final int MAX = 2000;
    // Batches of this many changes at a time
    private static final int BATCH = 300;

    public static boolean canRead(Context context) {
        return context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED;
    }

    // People of the personal address book that have a phone number: {lookup key, name}, by name
    public static List<String[]> people(Context context) {
        List<String[]> out = new ArrayList<>();
        if (!canRead(context)) return out;
        try (Cursor c = context.getContentResolver().query(ContactsContract.Contacts.CONTENT_URI,
                new String[]{ContactsContract.Contacts.LOOKUP_KEY, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY},
                ContactsContract.Contacts.HAS_PHONE_NUMBER + "=1", null,
                ContactsContract.Contacts.DISPLAY_NAME_PRIMARY + " COLLATE LOCALIZED ASC")) {
            if (c == null) return out;
            while (c.moveToNext()) {
                String key = c.getString(0), name = c.getString(1);
                if (key == null) continue;
                out.add(new String[]{key, name == null ? "?" : name});
            }
        } catch (RuntimeException e) {
            DebugLog.e("Contact bridge: could not list contacts", e);
        }
        return out;
    }

    // Labels (contact groups) of the personal address book: {id, title, count}
    public static List<String[]> labels(Context context) {
        List<String[]> out = new ArrayList<>();
        if (!canRead(context)) return out;
        try (Cursor c = context.getContentResolver().query(ContactsContract.Groups.CONTENT_SUMMARY_URI,
                new String[]{ContactsContract.Groups._ID, ContactsContract.Groups.TITLE,
                        ContactsContract.Groups.SUMMARY_COUNT, ContactsContract.Groups.ACCOUNT_NAME},
                ContactsContract.Groups.DELETED + "=0", null, ContactsContract.Groups.TITLE + " ASC")) {
            if (c == null) return out;
            while (c.moveToNext()) {
                String title = c.getString(1);
                if (title == null || title.isEmpty()) continue;
                String account = c.getString(3);
                out.add(new String[]{String.valueOf(c.getLong(0)),
                        account == null || account.isEmpty() ? title : title + " (" + account + ")",
                        String.valueOf(c.getInt(2))});
            }
        } catch (RuntimeException e) {
            DebugLog.e("Contact bridge: could not list labels", e);
        }
        return out;
    }

    // The chosen contacts, read from the personal address book, as the work side wants them:
    // [{key, name, phones: [[number, type, label]], emails: [[address, type, label]], org}]
    public static JSONArray readChosen(Context context) throws JSONException {
        ContentResolver resolver = context.getContentResolver();
        Set<String> keys = Plus.getSet(PREF_KEYS);
        Set<String> groups = Plus.getSet(PREF_GROUPS);
        Set<Long> ids = new HashSet<>();

        // People chosen one by one. A lookup key can change (contacts joined, synced again):
        // Android finds the person anyway, and the key kept here is brought up to date.
        Set<String> updatedKeys = new HashSet<>();
        List<String> keyList = new ArrayList<>(keys);
        for (int start = 0; start < keyList.size(); start += 500) {
            List<String> part = keyList.subList(start, Math.min(keyList.size(), start + 500));
            try (Cursor c = resolver.query(ContactsContract.Contacts.CONTENT_URI,
                    new String[]{ContactsContract.Contacts._ID, ContactsContract.Contacts.LOOKUP_KEY},
                    ContactsContract.Contacts.LOOKUP_KEY + " IN (" + placeholders(part.size()) + ")",
                    part.toArray(new String[0]), null)) {
                if (c != null) {
                    while (c.moveToNext()) {
                        ids.add(c.getLong(0));
                        updatedKeys.add(c.getString(1));
                    }
                }
            }
        }
        for (String key : keys) {
            if (updatedKeys.contains(key)) continue;
            // Not found as it was: ask Android to follow the person
            try {
                Uri found = ContactsContract.Contacts.lookupContact(resolver,
                        Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_LOOKUP_URI, key));
                if (found == null) continue; // deleted from the address book: no longer chosen
                ids.add(ContentUris.parseId(found));
                Uri lookup = ContactsContract.Contacts.getLookupUri(resolver, found);
                updatedKeys.add(lookup != null && lookup.getPathSegments().size() >= 3
                        ? lookup.getPathSegments().get(2) : key);
            } catch (RuntimeException e) {
                // Gone
            }
        }
        if (!updatedKeys.equals(keys)) Plus.putSet(PREF_KEYS, updatedKeys);

        // Everyone with a chosen label
        if (!groups.isEmpty()) {
            List<String> args = new ArrayList<>(groups);
            try (Cursor c = resolver.query(ContactsContract.Data.CONTENT_URI,
                    new String[]{ContactsContract.Data.CONTACT_ID},
                    ContactsContract.Data.MIMETYPE + "=? AND " + GroupMembership.GROUP_ROW_ID + " IN ("
                            + placeholders(args.size()) + ")",
                    concat(GroupMembership.CONTENT_ITEM_TYPE, args), null)) {
                if (c != null) while (c.moveToNext()) ids.add(c.getLong(0));
            }
        }

        JSONArray out = new JSONArray();
        if (ids.isEmpty()) return out;
        Map<Long, JSONObject> byId = new LinkedHashMap<>();
        List<String> idArgs = new ArrayList<>();
        for (Long id : ids) idArgs.add(String.valueOf(id));
        // SQLite takes at most 999 arguments at a time
        for (int start = 0; start < idArgs.size() && byId.size() < MAX; start += 500) {
            List<String> part = idArgs.subList(start, Math.min(idArgs.size(), start + 500));
            List<String> sel = new ArrayList<>(part);
            sel.add(StructuredName.CONTENT_ITEM_TYPE);
            sel.add(Phone.CONTENT_ITEM_TYPE);
            sel.add(Email.CONTENT_ITEM_TYPE);
            sel.add(Organization.CONTENT_ITEM_TYPE);
            try (Cursor c = resolver.query(ContactsContract.Data.CONTENT_URI,
                    new String[]{ContactsContract.Data.CONTACT_ID, ContactsContract.Data.LOOKUP_KEY,
                            ContactsContract.Data.DISPLAY_NAME_PRIMARY, ContactsContract.Data.MIMETYPE,
                            ContactsContract.Data.DATA1, ContactsContract.Data.DATA2, ContactsContract.Data.DATA3},
                    ContactsContract.Data.CONTACT_ID + " IN (" + placeholders(part.size()) + ") AND "
                            + ContactsContract.Data.MIMETYPE + " IN (?,?,?,?)",
                    sel.toArray(new String[0]), null)) {
                if (c == null) continue;
                while (c.moveToNext()) {
                    long id = c.getLong(0);
                    JSONObject contact = byId.get(id);
                    if (contact == null) {
                        if (c.getString(1) == null) continue;
                        contact = new JSONObject();
                        contact.put("key", c.getString(1));
                        contact.put("name", c.getString(2) == null ? "" : c.getString(2));
                        contact.put("phones", new JSONArray());
                        contact.put("emails", new JSONArray());
                        byId.put(id, contact);
                    }
                    String mime = c.getString(3), data1 = c.getString(4);
                    if (data1 == null || data1.isEmpty()) continue;
                    if (Phone.CONTENT_ITEM_TYPE.equals(mime)) {
                        contact.getJSONArray("phones").put(new JSONArray().put(data1).put(c.getInt(5))
                                .put(c.getString(6) == null ? "" : c.getString(6)));
                    } else if (Email.CONTENT_ITEM_TYPE.equals(mime)) {
                        contact.getJSONArray("emails").put(new JSONArray().put(data1).put(c.getInt(5))
                                .put(c.getString(6) == null ? "" : c.getString(6)));
                    } else if (Organization.CONTENT_ITEM_TYPE.equals(mime)) {
                        contact.put("org", data1);
                    }
                }
            }
        }
        for (JSONObject contact : byId.values()) out.put(contact);
        return out;
    }

    private static String placeholders(int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) b.append(i == 0 ? "?" : ",?");
        return b.toString();
    }

    private static String[] concat(String first, List<String> rest) {
        String[] out = new String[rest.size() + 1];
        out[0] = first;
        for (int i = 0; i < rest.size(); i++) out[i + 1] = rest.get(i);
        return out;
    }

    // ---- work side ----

    // The profile owner may give itself the contacts permission inside its own profile
    private static boolean allowSelf(Context context) {
        DevicePolicyManager dpm = Plus.dpm(context);
        for (String p : new String[]{Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS}) {
            if (context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED) continue;
            try {
                dpm.setPermissionGrantState(Plus.admin(context), context.getPackageName(), p,
                        DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED);
            } catch (RuntimeException e) {
                DebugLog.e("Contact bridge: could not allow " + p, e);
            }
        }
        return context.checkSelfPermission(Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED
                && context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED;
    }

    // Raw contacts of ours that still exist (the user may have deleted some in the Contacts app)
    private static Set<Long> alive(ContentResolver resolver, Map<String, Long> map) {
        Set<Long> alive = new HashSet<>();
        if (map.isEmpty()) return alive;
        List<String> ids = new ArrayList<>();
        for (Long id : map.values()) ids.add(String.valueOf(id));
        for (int start = 0; start < ids.size(); start += 500) {
            List<String> part = ids.subList(start, Math.min(ids.size(), start + 500));
            try (Cursor c = resolver.query(ContactsContract.RawContacts.CONTENT_URI,
                    new String[]{ContactsContract.RawContacts._ID},
                    ContactsContract.RawContacts._ID + " IN (" + placeholders(part.size()) + ") AND "
                            + ContactsContract.RawContacts.DELETED + "=0",
                    part.toArray(new String[0]), null)) {
                if (c != null) while (c.moveToNext()) alive.add(c.getLong(0));
            }
        }
        return alive;
    }

    private static Map<String, Long> readMap() {
        Map<String, Long> map = new HashMap<>();
        JSONObject o = Plus.getObject(PREF_MAP);
        for (Iterator<String> it = o.keys(); it.hasNext(); ) {
            String k = it.next();
            map.put(k, o.optLong(k));
        }
        return map;
    }

    private static void saveMap(Map<String, Long> map) {
        JSONObject o = new JSONObject();
        try {
            for (Map.Entry<String, Long> e : map.entrySet()) o.put(e.getKey(), e.getValue());
        } catch (JSONException e) {
            DebugLog.e("Contact bridge: could not save", e);
        }
        Plus.putObject(PREF_MAP, o);
    }

    // Write the given contacts into the profile. replace: remove our copies of anyone not in the list.
    // One at a time: the page and a background copy (LifeJob) may both write
    static synchronized Bundle write(Context context, String json, boolean replace) {
        if (json == null) return PlusCommands.error("Missing argument: contacts");
        JSONArray list;
        try {
            list = new JSONArray(json);
        } catch (JSONException e) {
            return PlusCommands.error("contacts is not a JSON array: " + e.getMessage());
        }
        if (list.length() > MAX) return PlusCommands.error("At most " + MAX + " contacts");
        if (!allowSelf(context)) return PlusCommands.error(context.getString(net.typeblog.shelter.R.string.life_contacts_no_permission));

        ContentResolver resolver = context.getContentResolver();
        Map<String, Long> map = readMap();
        Set<Long> alive = alive(resolver, map);
        int added = 0, updated = 0, removed = 0;
        Set<String> seen = new HashSet<>();

        ArrayList<ContentProviderOperation> ops = new ArrayList<>();
        // In the current batch: index of a new raw contact's insert -> its key
        Map<Integer, String> inserted = new HashMap<>();
        try {
            for (int i = 0; i < list.length(); i++) {
                JSONObject c = list.optJSONObject(i);
                if (c == null) continue;
                String key = c.optString("key", "");
                String name = c.optString("name", "").trim();
                if (key.isEmpty() || seen.contains(key)) continue;
                seen.add(key);
                Long raw = map.get(key);
                if (raw != null && alive.contains(raw)) {
                    // Ours and still there: its details are written again
                    ops.add(ContentProviderOperation.newDelete(ContactsContract.Data.CONTENT_URI)
                            .withSelection(ContactsContract.Data.RAW_CONTACT_ID + "=?", new String[]{String.valueOf(raw)})
                            .build());
                    addData(ops, -1, raw, name, c);
                    updated++;
                } else {
                    int index = ops.size();
                    ops.add(ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                            .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, localAccountType(context))
                            .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, localAccountName(context))
                            .build());
                    addData(ops, index, -1, name, c);
                    inserted.put(index, key);
                    added++;
                }
                if (ops.size() >= BATCH) {
                    apply(resolver, ops, inserted, map);
                    ops.clear();
                    inserted.clear();
                }
            }
            if (!ops.isEmpty()) apply(resolver, ops, inserted, map);
            ops.clear();

            if (replace) {
                // A copy is forgotten only once it is really gone, so a copy whose removal failed
                // or was cut short is still ours to remove next time
                List<String> going = new ArrayList<>();
                for (String key : new ArrayList<>(map.keySet())) {
                    if (seen.contains(key)) continue;
                    Long raw = map.get(key);
                    if (raw != null && alive.contains(raw)) {
                        ops.add(ContentProviderOperation.newDelete(
                                ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, raw)).build());
                        going.add(key);
                        removed++;
                    } else {
                        // Deleted by the user already
                        map.remove(key);
                    }
                    if (ops.size() >= BATCH) {
                        resolver.applyBatch(ContactsContract.AUTHORITY, ops);
                        for (String k : going) map.remove(k);
                        ops.clear();
                        going.clear();
                        saveMap(map);
                    }
                }
                if (!ops.isEmpty()) {
                    resolver.applyBatch(ContactsContract.AUTHORITY, ops);
                    for (String k : going) map.remove(k);
                }
            }
        } catch (Exception e) {
            saveMap(map);
            DebugLog.e("Contact bridge: writing failed", e);
            return PlusCommands.error(e.toString());
        }
        saveMap(map);
        Plus.store().setLong(PREF_WORK_LAST, System.currentTimeMillis());
        DebugLog.d("Contact bridge: " + added + " added, " + updated + " updated, " + removed + " removed");
        Bundle r = PlusCommands.ok();
        r.putInt("added", added);
        r.putInt("updated", updated);
        r.putInt("removed", removed);
        r.putInt("count", map.size());
        return r;
    }

    // The phone's own address book, not tied to any online account. Android 15 names it; before
    // that it is "no account".
    private static String localAccountName(Context context) {
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            try {
                return ContactsContract.RawContacts.getLocalAccountName(context);
            } catch (RuntimeException e) {
                return null;
            }
        }
        return null;
    }

    private static String localAccountType(Context context) {
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            try {
                return ContactsContract.RawContacts.getLocalAccountType(context);
            } catch (RuntimeException e) {
                return null;
            }
        }
        return null;
    }

    private static void apply(ContentResolver resolver, ArrayList<ContentProviderOperation> ops,
                              Map<Integer, String> inserted, Map<String, Long> map) throws Exception {
        ContentProviderResult[] results = resolver.applyBatch(ContactsContract.AUTHORITY, ops);
        for (Map.Entry<Integer, String> e : inserted.entrySet()) {
            int index = e.getKey();
            if (index < results.length && results[index].uri != null) {
                map.put(e.getValue(), ContentUris.parseId(results[index].uri));
            }
        }
        // Kept after every batch: if Shelter is stopped half-way, the copies made so far are
        // still known as ours (no doubles next time, and "Remove copies" finds them)
        saveMap(map);
    }

    // The rows of one contact: its name, numbers, e-mail addresses and company. Either for a raw
    // contact inserted earlier in the same batch (backRef) or for an existing one (raw).
    private static void addData(ArrayList<ContentProviderOperation> ops, int backRef, long raw, String name,
                                JSONObject c) {
        List<android.content.ContentValues> rows = new ArrayList<>();
        android.content.ContentValues v = new android.content.ContentValues();
        v.put(ContactsContract.Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE);
        v.put(StructuredName.DISPLAY_NAME, name);
        rows.add(v);
        JSONArray phones = c.optJSONArray("phones");
        if (phones != null) {
            for (int i = 0; i < phones.length() && i < 20; i++) {
                JSONArray p = phones.optJSONArray(i);
                if (p == null || p.optString(0).isEmpty()) continue;
                v = new android.content.ContentValues();
                v.put(ContactsContract.Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE);
                v.put(Phone.NUMBER, p.optString(0));
                v.put(Phone.TYPE, p.optInt(1, Phone.TYPE_MOBILE));
                if (!p.optString(2).isEmpty()) v.put(Phone.LABEL, p.optString(2));
                rows.add(v);
            }
        }
        JSONArray emails = c.optJSONArray("emails");
        if (emails != null) {
            for (int i = 0; i < emails.length() && i < 20; i++) {
                JSONArray p = emails.optJSONArray(i);
                if (p == null || p.optString(0).isEmpty()) continue;
                v = new android.content.ContentValues();
                v.put(ContactsContract.Data.MIMETYPE, Email.CONTENT_ITEM_TYPE);
                v.put(Email.ADDRESS, p.optString(0));
                v.put(Email.TYPE, p.optInt(1, Email.TYPE_OTHER));
                if (!p.optString(2).isEmpty()) v.put(Email.LABEL, p.optString(2));
                rows.add(v);
            }
        }
        String org = c.optString("org", "");
        if (!org.isEmpty()) {
            v = new android.content.ContentValues();
            v.put(ContactsContract.Data.MIMETYPE, Organization.CONTENT_ITEM_TYPE);
            v.put(Organization.COMPANY, org);
            rows.add(v);
        }
        for (android.content.ContentValues row : rows) {
            ContentProviderOperation.Builder b = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValues(row);
            if (backRef >= 0) b.withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, backRef);
            else b.withValue(ContactsContract.Data.RAW_CONTACT_ID, raw);
            ops.add(b.build());
        }
    }

    // Remove every copy Shelter made (the personal originals are not touched)
    static synchronized Bundle clear(Context context) {
        Map<String, Long> map = readMap();
        int removed = 0;
        if (!map.isEmpty()) {
            if (!allowSelf(context)) return PlusCommands.error(context.getString(net.typeblog.shelter.R.string.life_contacts_no_permission));
            ContentResolver resolver = context.getContentResolver();
            Set<Long> alive = alive(resolver, map);
            ArrayList<ContentProviderOperation> ops = new ArrayList<>();
            try {
                for (Long raw : alive) {
                    ops.add(ContentProviderOperation.newDelete(
                            ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, raw)).build());
                    removed++;
                    if (ops.size() >= BATCH) {
                        resolver.applyBatch(ContactsContract.AUTHORITY, ops);
                        ops.clear();
                    }
                }
                if (!ops.isEmpty()) resolver.applyBatch(ContactsContract.AUTHORITY, ops);
            } catch (Exception e) {
                DebugLog.e("Contact bridge: removing failed", e);
                return PlusCommands.error(e.toString());
            }
        }
        Plus.putObject(PREF_MAP, new JSONObject());
        Plus.store().setLong(PREF_WORK_LAST, 0);
        Bundle r = PlusCommands.ok();
        r.putInt("removed", removed);
        return r;
    }

    static Bundle info(Context context) {
        Bundle r = PlusCommands.ok();
        Map<String, Long> map = readMap();
        int count = map.size();
        if (count > 0 && context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            try {
                count = alive(context.getContentResolver(), map).size();
            } catch (RuntimeException e) {
                // Keep the stored number
            }
        }
        r.putInt("count", count);
        r.putLong("last", Plus.store().getLong(PREF_WORK_LAST, 0));
        // A copy started by an automation app that is still waiting or running, and how the
        // last one went
        r.putBoolean("pending", LifeJob.pending(context, LifeJob.JOB_CONTACTS));
        r.putString("lastError", LifeJob.lastError(LifeJob.JOB_CONTACTS));
        return r;
    }
}
