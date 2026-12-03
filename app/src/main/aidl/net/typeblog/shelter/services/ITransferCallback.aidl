// ITransferCallback.aidl
package net.typeblog.shelter.services;

// Tells the sending profile how a "Send to work / personal profile" transfer went
interface ITransferCallback {
    void done(int copied, int failed);
}
