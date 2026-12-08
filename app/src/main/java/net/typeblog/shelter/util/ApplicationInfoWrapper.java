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
            info.mVersionName = source.readString();
            info.mLastUpdateTime = source.readLong();
            info.mCopiedBuiltIn = source.readByte() != 0;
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
    private String mVersionName = null;
    private long mLastUpdateTime = 0;
    private boolean mCopiedBuiltIn = false;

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
            // In Shelter's own language, also when the work profile lists its apps with no
            // screen open (AppLocales)
            mLabel = AppLocales.label(pm, info).toString();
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

    // Only used from ShelterService
    public ApplicationInfoWrapper setVersion(String versionName, long lastUpdateTime) {
        mVersionName = versionName;
        mLastUpdateTime = lastUpdateTime;
        return this;
    }

    // Only used from ShelterService: a built-in app the user copied into this profile
    // (Plus.copiedBuiltIn())
    public ApplicationInfoWrapper setCopiedBuiltIn(boolean copied) {
        mCopiedBuiltIn = copied;
        return this;
    }

    public boolean isCopiedBuiltIn() {
        return mCopiedBuiltIn;
    }

    public String getVersionName() {
        return mVersionName;
    }

    public long getLastUpdateTime() {
        return mLastUpdateTime;
    }

    // Whether the package is installed for the user this list belongs to. A system app that is
    // present on the device but switched off in the work profile is not.
    public boolean isInstalled() {
        return (mFlags & ApplicationInfo.FLAG_INSTALLED) != 0;
    }

    // Paused by Shelter: stays installed and visible, but cannot be opened and stays silent
    public boolean isSuspended() {
        return (mFlags & ApplicationInfo.FLAG_SUSPENDED) != 0;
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

    // A system app that got an update (Chrome, Gmail, YouTube). Part of the flags, which
    // already travel between the profiles.
    public boolean isUpdatedSystem() {
        return (mFlags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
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
        dest.writeString(mVersionName);
        dest.writeLong(mLastUpdateTime);
        dest.writeByte((byte) (mCopiedBuiltIn ? 1 : 0));
    }

    @Override
    public int describeContents() {
        return 0;
    }
}
