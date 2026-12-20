package com.afwsamples.testdpc.clone;

import com.afwsamples.testdpc.clone.CloneAppInfo;

interface IPrivilegedCloneService {
    // Shizuku required destroy transaction code.
    void destroy() = 16777114;

    int getUid() = 1;
    int detectWorkProfileUserId() = 2;
    List<CloneAppInfo> listApps(int sourceUserId, int targetUserId, boolean includeSystem) = 3;
    byte[] getAppIcon(String packageName, int sourceUserId) = 4;
    String clonePackage(String packageName, int targetUserId) = 5;
}
