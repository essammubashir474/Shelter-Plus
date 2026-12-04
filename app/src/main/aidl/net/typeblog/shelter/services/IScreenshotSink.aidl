// IScreenshotSink.aidl
package net.typeblog.shelter.services;

import android.os.Bundle;
import net.typeblog.shelter.util.IUriOpener;

// Implemented in the main profile: takes a screenshot of the work profile and stores it
interface IScreenshotSink {
    void onScreenshot(IUriOpener opener, String name, String mime);
    // Any picture or video: stored below relativePath; true once it has been stored completely
    boolean store(IUriOpener opener, String name, String mime, String relativePath, boolean toClipboard);
    // Shelter Plus: anything else the work profile reports (a work notification for the watch,
    // a changed mode for automation apps)
    Bundle event(String kind, in Bundle data);
}
