package net.typeblog.shelter.plus;

import android.content.Context;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import net.typeblog.shelter.util.DebugLog;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

// Removes the location and camera details from a photo before it goes to the other profile
// (feature 11). Works for JPEG; other formats are sent as they are.
public final class PhotoPrivacy {
    private PhotoPrivacy() {
    }

    private static final String[] TAGS = {
            ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
            ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
            ExifInterface.TAG_GPS_PROCESSING_METHOD, ExifInterface.TAG_GPS_AREA_INFORMATION,
            ExifInterface.TAG_GPS_SPEED, ExifInterface.TAG_GPS_SPEED_REF,
            ExifInterface.TAG_GPS_IMG_DIRECTION, ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
            ExifInterface.TAG_GPS_DEST_LATITUDE, ExifInterface.TAG_GPS_DEST_LONGITUDE,
            ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_SOFTWARE,
            "CameraOwnerName", "BodySerialNumber", "LensSerialNumber", "LensMake", "LensModel",
            ExifInterface.TAG_IMAGE_UNIQUE_ID, ExifInterface.TAG_USER_COMMENT, ExifInterface.TAG_ARTIST,
    };

    // A cleaned copy to read from, or null to send the original
    public static ParcelFileDescriptor stripped(Context context, Uri uri, String mime) {
        if (mime == null || !(mime.equals("image/jpeg") || mime.equals("image/jpg"))) return null;
        File tmp = new File(context.getCacheDir(), "send-" + Math.abs(uri.hashCode()) + ".jpg");
        try (InputStream in = context.getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(tmp)) {
            if (in == null) return null;
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } catch (Exception e) {
            DebugLog.e("Photo privacy: could not copy", e);
            return null;
        }
        try {
            ExifInterface exif = new ExifInterface(tmp.getAbsolutePath());
            boolean any = false;
            for (String tag : TAGS) {
                if (exif.getAttribute(tag) != null) {
                    exif.setAttribute(tag, null);
                    any = true;
                }
            }
            if (any) exif.saveAttributes();
            ParcelFileDescriptor pfd = ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY);
            // The open descriptor keeps the data readable; the name can go
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return pfd;
        } catch (Exception e) {
            DebugLog.e("Photo privacy: could not clean the photo", e);
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return null;
        }
    }
}
