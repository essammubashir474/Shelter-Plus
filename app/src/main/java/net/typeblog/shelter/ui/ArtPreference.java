package net.typeblog.shelter.ui;

import android.content.Context;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import net.typeblog.shelter.R;

// A picture at the top of a page or a section (design/assets/07-illustrations). It only
// decorates: not clickable, and skipped by screen readers.
public class ArtPreference extends Preference {
    private final int mArt;
    private final int mHeightDp;

    public ArtPreference(Context context, int art, int heightDp) {
        super(context);
        mArt = art;
        mHeightDp = heightDp;
        setLayoutResource(R.layout.pref_art);
        setPersistent(false);
        setSelectable(false);
        setIconSpaceReserved(false);
    }

    @Override
    public void onBindViewHolder(@NonNull PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        holder.setDividerAllowedAbove(false);
        holder.setDividerAllowedBelow(false);
        ImageView image = (ImageView) holder.findViewById(R.id.pref_art_image);
        ViewGroup.LayoutParams lp = image.getLayoutParams();
        lp.height = ListStyle.dp(getContext(), mHeightDp);
        image.setLayoutParams(lp);
        image.setImageResource(mArt);
    }
}
