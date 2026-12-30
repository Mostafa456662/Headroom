package io.github.mostafa456662.headroom;

import android.os.Bundle;

interface IMonitor {
    /** Reserved transaction id Shizuku uses to shut the service down. */
    void destroy() = 16777114;
    Bundle snapshot() = 1;
    String killBackground(String pkg, int userId) = 3;
    String forceStop(String pkg, int userId) = 4;
    String trimCaches() = 5;
    String setRestricted(String pkg, int userId, boolean restricted) = 6;
    /** Package names, one per line. */
    String restrictedPackages(int userId) = 7;
    String setAnimationScale(String scale) = 8;
    String grantUsageAccess(String pkg, int userId) = 9;
}
