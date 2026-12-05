package net.typeblog.shelter.ui;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceViewHolder;

import net.typeblog.shelter.R;

// A section title that can carry an (i) at its end: the section's explanations, which are kept
// off the page so the settings come first, open from there.
public class InfoCategory extends PreferenceCategory {
    private boolean mHasInfo = false;
    private Runnable mOnInfo = null;

    public InfoCategory(Context context) {
        super(context);
        setIconSpaceReserved(false);
    }

    void setInfo(boolean has, Runnable onInfo) {
        boolean changed = has != mHasInfo;
        mHasInfo = has && onInfo != null;
        mOnInfo = onInfo;
        if (changed) notifyChanged();
    }

    boolean hasInfo() {
        return mHasInfo;
    }

    @Override
    public void onBindViewHolder(@NonNull PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        TextView t = (TextView) holder.findViewById(android.R.id.title);
        View row = holder.itemView;
        // Views are recycled between sections: undo everything when there is nothing to show
        if (!mHasInfo || t == null) {
            if (t != null) t.setCompoundDrawablesRelative(null, null, null, null);
            row.setOnClickListener(null);
            row.setClickable(false);
            row.setFocusable(false);
            row.setContentDescription(null);
            return;
        }
        Context c = getContext();
        Drawable info = ContextCompat.getDrawable(c, R.drawable.ic_p_about);
        if (info != null) {
            info = info.mutate();
            int size = ListStyle.dp(c, 18);
            info.setBounds(0, 0, size, size);
            info.setTint(t.getCurrentTextColor());
        }
        t.setCompoundDrawablesRelative(null, null, info, null);
        t.setCompoundDrawablePadding(ListStyle.dp(c, 8));
        // A section title is bound as disabled (it is not a setting): this one can be tapped.
        // The next bind sets it back.
        row.setEnabled(true);
        row.setClickable(true);
        row.setFocusable(true);
        // Screen readers say "About Deep lock": the title, and that a tap explains it
        row.setContentDescription(c.getString(R.string.plus_about_section, getTitle()));
        row.setOnClickListener(v -> {
            ListStyle.feedback(v);
            if (mOnInfo != null) mOnInfo.run();
        });
    }
}
