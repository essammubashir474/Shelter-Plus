package net.typeblog.shelter.plus;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;

import androidx.core.content.ContextCompat;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;

// "Call my helper" (idea 68): a big button on the home screen that opens the phone app with the
// helper's number already typed in. Pressing call stays with the person; Shelter needs no
// permission to make calls.
public final class LifeHelper {
    private LifeHelper() {
    }

    public static Bundle pinCallShortcut(Context context, String name, String number) {
        if (number == null || number.trim().isEmpty()) return PlusCommands.error("Missing argument: number");
        StringBuilder clean = new StringBuilder();
        for (char ch : number.toCharArray()) {
            if ((ch >= '0' && ch <= '9') || ch == '+' || ch == '*' || ch == '#') clean.append(ch);
        }
        if (clean.length() < 2) return PlusCommands.error(context.getString(R.string.life_helper_bad_number));
        if (name == null || name.trim().isEmpty()) name = context.getString(R.string.life_helper_default_name);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return PlusCommands.error(context.getString(R.string.life_helper_unsupported));
        }
        ShortcutManager sm = context.getSystemService(ShortcutManager.class);
        if (sm == null || !sm.isRequestPinShortcutSupported()) {
            return PlusCommands.error(context.getString(R.string.life_helper_unsupported));
        }
        Intent dial = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(clean.toString())));
        String label = context.getString(R.string.life_helper_label, name.trim());
        try {
            ShortcutInfo info = new ShortcutInfo.Builder(context, "life_helper_" + clean)
                    .setShortLabel(label.length() > 24 ? name.trim() : label)
                    .setLongLabel(label)
                    .setIcon(Icon.createWithBitmap(icon(context)))
                    .setIntent(dial)
                    .build();
            if (!sm.requestPinShortcut(info, null)) {
                return PlusCommands.error(context.getString(R.string.life_helper_unsupported));
            }
        } catch (RuntimeException e) {
            DebugLog.e("Helper shortcut: could not pin", e);
            return PlusCommands.error(e.toString());
        }
        return PlusCommands.ok();
    }

    // A large green round button with a white handset
    private static Bitmap icon(Context context) {
        int size = (int) (108 * context.getResources().getDisplayMetrics().density);
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xFF2E7D32);
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint);
        Drawable phone = ContextCompat.getDrawable(context, R.drawable.ic_life_call);
        if (phone != null) {
            int inset = size / 4;
            phone.setBounds(inset, inset, size - inset, size - inset);
            phone.draw(canvas);
        }
        return bitmap;
    }
}
