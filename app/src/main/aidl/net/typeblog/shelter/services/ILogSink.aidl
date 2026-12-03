// ILogSink.aidl
package net.typeblog.shelter.services;

// Receives debug log lines from the Shelter process in the other profile
interface ILogSink {
    oneway void log(String line);
}
