package net.typeblog.shelter.plus;

import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.PersistableBundle;
import android.provider.Settings;
import android.widget.Toast;

import net.typeblog.shelter.R;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Verification codes for work apps. Android never lets work apps read SMS, so a second WhatsApp
// or a bank app in the work profile cannot fill in its code by itself. Shelter in the personal
// profile (with notification access the user grants) sees the SMS notification, finds the code
// and offers a "Copy" button; the code can then be pasted in the work app.
public final class CodeRelay {
    private CodeRelay() {
    }

    public static final String PREF = "plus_code_relay";

    // Words near a code, in the languages Shelter's users write in most
    private static final Pattern KEYWORDS = Pattern.compile(
            "(code|otp|verif|passcode|pin\\b|password|kode|c[oó]digo|codice|doğrulama|şifre|"
                    + "رمز|كود|التحقق|تحقق|код|пароль|подтвержд|验证码|校验码|動態|驗證碼|코드|인증|"
                    + "कोड|ओटीपी|सत्यापन|কোড|কোডটি|کوڈ|mã|xác)", Pattern.CASE_INSENSITIVE);
    // 4 to 8 digits, optionally split by a space or dash in the middle (123-456), or G-123456
    private static final Pattern CODE = Pattern.compile("(?<![\\d+])(?:[A-Z]-)?(\\d{3}[ -]?\\d{3}|\\d{4,8})(?!\\d)");

    public static boolean enabled() {
        return Plus.store().getBoolean(PREF, false);
    }

    public static boolean hasAccess(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            // Android's own list of approved listeners. The setting below does not always name
            // this listener in the personal profile although it is approved (seen on Android 16).
            try {
                android.app.NotificationManager nm = context.getSystemService(android.app.NotificationManager.class);
                if (nm != null && nm.isNotificationListenerAccessGranted(new ComponentName(context, CodeRelayService.class))) {
                    return true;
                }
            } catch (RuntimeException e) {
                // Ask the setting instead
            }
        }
        String flat = Settings.Secure.getString(context.getContentResolver(), "enabled_notification_listeners");
        return flat != null && flat.contains(new ComponentName(context, CodeRelayService.class).flattenToString());
    }

    public static Intent accessSettings(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                            new ComponentName(context, CodeRelayService.class).flattenToString());
        }
        return new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
    }

    // The code in a message, or null
    public static String find(CharSequence text) {
        if (text == null) return null;
        String s = text.toString();
        if (!KEYWORDS.matcher(s).find()) return null;
        Matcher m = CODE.matcher(s);
        String first = null;
        while (m.find()) {
            String code = m.group(1).replaceAll("[ -]", "");
            if (first == null) first = code;
            // A year ("valid until 2026") is rarely the code when there is another number
            boolean yearLike = code.length() == 4 && (code.startsWith("19") || code.startsWith("20"));
            if (!yearLike) return code;
        }
        return first;
    }

    static void offer(Context context, String code, String from) {
        Intent copy = new Intent(context, PlusReceiver.class).setAction(PlusReceiver.ACTION_COPY_CODE).putExtra("code", code);
        PendingIntent pi = PendingIntent.getBroadcast(context, 0x5e1c, copy,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PlusNotify.postWithAction(context, PlusNotify.ID_CODE,
                context.getString(R.string.code_found_title, code),
                context.getString(R.string.code_found_desc, from), context.getString(R.string.code_copy), pi,
                5 * 60_000L);
    }

    static void copy(Context context, String code) {
        if (code == null) return;
        ClipboardManager cm = context.getSystemService(ClipboardManager.class);
        if (cm != null) {
            ClipData clip = ClipData.newPlainText("code", code);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                PersistableBundle extras = new PersistableBundle();
                extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
                clip.getDescription().setExtras(extras);
            }
            cm.setPrimaryClip(clip);
        }
        Toast.makeText(context, context.getString(R.string.code_copied, code), Toast.LENGTH_SHORT).show();
        PlusNotify.cancel(context, PlusNotify.ID_CODE);
    }
}
