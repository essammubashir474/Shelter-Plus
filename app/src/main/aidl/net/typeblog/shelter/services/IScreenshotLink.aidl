// IScreenshotLink.aidl
package net.typeblog.shelter.services;

import net.typeblog.shelter.services.IScreenshotSink;
import net.typeblog.shelter.util.IUriOpener;

// Implemented in the work profile: lets the main profile hand over its sink, so that later
// screenshots can be passed directly instead of through a cross-profile activity
interface IScreenshotLink {
    void register(IScreenshotSink sink);
    // The other direction: a picture or video of the main profile, to be stored in the same
    // folder of the work profile. True once it has been stored completely.
    boolean store(IUriOpener opener, String name, String mime, String relativePath);
}
