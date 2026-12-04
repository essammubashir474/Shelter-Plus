// IFileReceiver.aidl
package net.typeblog.shelter.services;

import net.typeblog.shelter.util.IUriOpener;

// Implemented by the profile that receives a batch of files from the other one
// ("rescue files": everything in the work profile's storage is handed to the main profile)
interface IFileReceiver {
    // Store one file; relativePath is its folder in the sender's storage. False if it failed.
    boolean store(IUriOpener opener, String name, String mime, String relativePath);
    void progress(int done, int total);
    // mediaOnly: only pictures and videos could be read (no access to all files)
    void finished(int copied, int failed, boolean mediaOnly);
}
