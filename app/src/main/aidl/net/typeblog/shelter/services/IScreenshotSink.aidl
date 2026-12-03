// IScreenshotSink.aidl
package net.typeblog.shelter.services;

import net.typeblog.shelter.util.IUriOpener;

// Implemented in the main profile: takes a screenshot of the work profile and stores it
interface IScreenshotSink {
    void onScreenshot(IUriOpener opener, String name, String mime);
}
