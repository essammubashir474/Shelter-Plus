// IScreenshotLink.aidl
package net.typeblog.shelter.services;

import net.typeblog.shelter.services.IScreenshotSink;

// Implemented in the work profile: lets the main profile hand over its sink, so that later
// screenshots can be passed directly instead of through a cross-profile activity
interface IScreenshotLink {
    void register(IScreenshotSink sink);
}
