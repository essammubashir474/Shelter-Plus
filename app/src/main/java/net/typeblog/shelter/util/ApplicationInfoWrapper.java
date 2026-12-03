package net.typeblog.shelter.util;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Parcel;
import android.os.Parcelable;

// A small description of an installed application that is cheap to send across
// the profile boundary.
// This used to wrap a full ApplicationInfo, but a list of those can easily exceed
// the 1MB limit of a Binder transaction (each one carries every split, shared library,
// overlay path etc.). When that happened the list from the other profile was silently
// dropped and the app list stayed empty. Only the fields Shelter actually uses are kept.
public class ApplicationInfoWrapper implements Parcelable {
    public static final Parcelable.Creator<ApplicationInfoWrapper> CREATOR = new Parcelable.Creator<ApplicationInfoWrapper>() {
        @Override
        public ApplicationInfoWrapper[] newArray(int size) {
            return new ApplicationInfoWrapper[size];
        }

        @Override
        public ApplicationInfoWrapper createFromParcel(Parcel source) {
            ApplicationInfoWrapper info = new ApplicationInfoWrapper();
            info.mPackageName = source.readString();
            info.mLabel = source.readString();
            info.mSourceDir = source.readString();
            info.mSplitApks = source.createStringArray();
            info.mFlags = source.readInt();
            info.mEnabled = source.readByte() != 0;
            info.mIsHidden = source.readByte() != 0;
            return info;
        }
    };

    private String mPackageName = null;
    private String mLabel = null;
    private String mSourceDir = null;
    private String[] mSplitApks = null;
    private int mFlags = 0;
    private boolean mEnabled = true;
    private boolean mIsHidden = false;

    private ApplicationInfoWrapper() {}

    public ApplicationInfoWrapper(ApplicationInfo info) {
        mPackageName = info.packageName;
        mSourceDir = info.sourceDir;
        mSplitApks = info.splitSourceDirs;
        mFlags = info.flags;
        mEnabled = info.enabled;
    }

    public ApplicationInfoWrapper loadLabel(PackageManager pm, ApplicationInfo info) {
        try {
            mLabel = pm.getApplicationLabel(info).toString();
        } catch (RuntimeException e) {
            // Resources of a half-installed / broken package may fail to load
            mLabel = null;
        }
        if (mLabel == null) mLabel = mPackageName;
        return this;
    }

    // Only used from ShelterService
    public ApplicationInfoWrapper setHidden(boolean hidden) {
        mIsHidden = hidden;
        return this;
    }

    public String getPackageName() {
        return mPackageName;
    }

    public String getLabel() {
        return mLabel;
    }

    public String getSourceDir() {
        return mSourceDir;
    }

    public String[] getSplitApks() {
        return mSplitApks;
    }

    // NOTE: This does not relate to the "freezing" feature in Shelter
    public boolean getEnabled() {
        return mEnabled;
    }

    public boolean isHidden() {
        return mIsHidden;
    }

    public boolean isSystem() {
        return (mFlags & ApplicationInfo.FLAG_SYSTEM) != 0;
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeString(mPackageName);
        dest.writeString(mLabel);
        dest.writeString(mSourceDir);
        dest.writeStringArray(mSplitApks);
        dest.writeInt(mFlags);
        dest.writeByte((byte) (mEnabled ? 1 : 0));
        dest.writeByte((byte) (mIsHidden ? 1 : 0));
    }

    @Override
    public int describeContents() {
        return 0;
    }
}
