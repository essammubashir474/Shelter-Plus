package net.typeblog.shelter.ui;

import android.content.Context;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import net.typeblog.shelter.R;

// A row that only shows something (a number, a result, a state) and does nothing when tapped.
// The preference library paints the title of such a row in the pale colour of its description,
// which makes it look switched off; this row keeps the normal title colour. A row that really is
// switched off (setEnabled(false)) still fades, through the colour list.
public class InfoPreference extends Preference {
    public InfoPreference(Context context) {
        super(context);
    }

    @Override
    public void onBindViewHolder(@NonNull PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        // Recycled rows get their first colour back from PreferenceViewHolder before each bind
        if (isSelectable() || !isEnabled()) return;
        View title = holder.findViewById(android.R.id.title);
        if (title instanceof TextView) {
            ((TextView) title).setTextColor(
                    ContextCompat.getColorStateList(getContext(), R.color.plus_text_primary));
        }
    }
}
