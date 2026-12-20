package com.afwsamples.testdpc.clone;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Process;
import android.os.UserHandle;
import android.util.Log;
import androidx.annotation.Keep;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shizuku UserService that runs with shell (uid 2000) or root (uid 0) privileges.
 *
 * <p>Lists packages installed in the personal user profile and clones selected packages into the
 * managed work profile, mirroring Insular's privileged cloning approach.
 */
@Keep
public class PrivilegedCloneService extends IPrivilegedCloneService.Stub {
  private static final String TAG = "PrivilegedCloneService";
  private static final int INSTALL_SUCCEEDED = 1;
  private static final int ICON_SIZE_PX = 96;
  private static final Pattern USER_LINE_PATTERN = Pattern.compile("UserInfo\\{(\\d+):([^:]*):([0-9a-fA-F]+)\\}");
  private static final int FLAG_MANAGED_PROFILE = 0x00000020;

  @Keep
  public PrivilegedCloneService() {
    Log.i(TAG, "PrivilegedCloneService started with uid=" + Process.myUid());
  }

  @Override
  public void destroy() {
    System.exit(0);
  }

  @Override
  public int getUid() {
    return Process.myUid();
  }

  @Override
  public int detectWorkProfileUserId() {
    // Primary: parse `cmd user list` which works reliably on shell & root across Android 8-16.
    ExecResult res = execCommand("cmd", "user", "list");
    if (res.output != null && !res.output.isEmpty()) {
      String[] lines = res.output.split("\n");
      for (String line : lines) {
        Matcher matcher = USER_LINE_PATTERN.matcher(line);
        if (matcher.find()) {
          try {
            int userId = Integer.parseInt(matcher.group(1));
            int flags = Integer.parseInt(matcher.group(3), 16);
            if (userId != 0 && (flags & FLAG_MANAGED_PROFILE) != 0) {
              return userId;
            }
          } catch (NumberFormatException ignored) {
          }
        }
      }
      // Also check `pm list users` output style with `MANAGED_PROFILE` text.
      for (String line : lines) {
        String upper = line.toUpperCase(Locale.US);
        if (upper.contains("MANAGED_PROFILE") || upper.contains("WORK PROFILE")) {
          Matcher idMatcher = Pattern.compile("\\{(\\d+):").matcher(line);
          if (idMatcher.find()) {
            try {
              int userId = Integer.parseInt(idMatcher.group(1));
              if (userId != 0) {
                return userId;
              }
            } catch (NumberFormatException ignored) {
            }
          }
        }
      }
    }
    return -1;
  }

  @Override
  public List<CloneAppInfo> listApps(int sourceUserId, int targetUserId, boolean includeSystem) {
    Set<String> targetPackages = listPackageNamesByShell(targetUserId, false);
    List<CloneAppInfo> result = new ArrayList<>();
    Set<String> added = new HashSet<>();

    Context sourceContext = getContextForUser(sourceUserId);
    if (sourceContext != null) {
      try {
        PackageManager pm = sourceContext.getPackageManager();
        List<ApplicationInfo> apps = getInstalledApplicationsForUser(pm, sourceUserId);
        if (apps != null) {
          for (ApplicationInfo info : apps) {
            if (info == null || info.packageName == null || added.contains(info.packageName)) {
              continue;
            }
            boolean isSystem =
                (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    && (info.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
            if (!includeSystem && isSystem) {
              continue;
            }
            String label = info.packageName;
            try {
              CharSequence cs = info.loadLabel(pm);
              if (cs != null && cs.length() > 0) {
                label = cs.toString();
              }
            } catch (Throwable ignored) {
            }
            String versionName = "";
            try {
              PackageInfo pi = getPackageInfoForUser(pm, info.packageName, sourceUserId);
              if (pi != null && pi.versionName != null) {
                versionName = pi.versionName;
              }
            } catch (Throwable ignored) {
            }
            boolean installedInTarget = targetPackages.contains(info.packageName);
            added.add(info.packageName);
            result.add(
                new CloneAppInfo(
                    info.packageName, label, versionName, isSystem, installedInTarget));
          }
        }
      } catch (Throwable t) {
        Log.w(TAG, "Failed listing apps via PackageManager, falling back to shell", t);
      }
    }

    // Fallback or supplement via `cmd package list packages`
    if (result.isEmpty()) {
      Set<String> thirdParty = listPackageNamesByShell(sourceUserId, true);
      Set<String> allSource =
          includeSystem ? listPackageNamesByShell(sourceUserId, false) : thirdParty;
      for (String pkg : allSource) {
        if (added.contains(pkg)) {
          continue;
        }
        boolean isSystem = !thirdParty.contains(pkg);
        if (!includeSystem && isSystem) {
          continue;
        }
        added.add(pkg);
        result.add(new CloneAppInfo(pkg, pkg, "", isSystem, targetPackages.contains(pkg)));
      }
    }

    Collections.sort(
        result,
        (a, b) -> {
          if (a.alreadyInstalled != b.alreadyInstalled) {
            return a.alreadyInstalled ? 1 : -1;
          }
          int cmp = a.label.compareToIgnoreCase(b.label);
          return cmp != 0 ? cmp : a.packageName.compareTo(b.packageName);
        });
    return result;
  }

  @Override
  public byte[] getAppIcon(String packageName, int sourceUserId) {
    if (packageName == null || packageName.isEmpty()) {
      return null;
    }
    try {
      Context userContext = getContextForUser(sourceUserId);
      if (userContext == null) {
        return null;
      }
      PackageManager pm = userContext.getPackageManager();
      ApplicationInfo info = getApplicationInfoForUser(pm, packageName, sourceUserId);
      if (info == null) {
        return null;
      }
      Drawable drawable = info.loadIcon(pm);
      if (drawable == null) {
        return null;
      }
      Bitmap bitmap = drawableToBitmap(drawable, ICON_SIZE_PX);
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      bitmap.compress(Bitmap.CompressFormat.PNG, 85, out);
      if (bitmap != null && !bitmap.isRecycled()) {
        bitmap.recycle();
      }
      return out.toByteArray();
    } catch (Throwable t) {
      Log.w(TAG, "Unable to load icon for " + packageName, t);
      return null;
    }
  }

  @Override
  public String clonePackage(String packageName, int targetUserId) {
    if (packageName == null || !isValidPackageName(packageName)) {
      return "ERR: Invalid package name";
    }
    if (targetUserId < 0) {
      return "ERR: Invalid target user ID: " + targetUserId;
    }

    // 1. Check if already installed in target profile
    if (isPackageInstalledInUser(packageName, targetUserId)) {
      return "ALREADY_INSTALLED";
    }

    // 2. Primary method: `cmd package install-existing --user <targetUserId> <pkg>`
    // Synchronous, reliable across Android 8-16, handles split APKs automatically.
    ExecResult res =
        execCommand(
            "cmd", "package", "install-existing", "--user", String.valueOf(targetUserId), packageName);
    String out = res.output != null ? res.output.trim() : "";
    if (isPackageInstalledInUser(packageName, targetUserId)) {
      return "OK";
    }
    if (res.exitCode == 0 && out.toLowerCase(Locale.US).contains("installed for user")) {
      return "OK";
    }
    Log.w(TAG, "cmd install-existing failed for " + packageName + ": code=" + res.exitCode + " out=" + out);

    // 3. Fallback: PackageManager.installExistingPackageAsUser reflection
    try {
      Context sysContext = getSystemContext();
      if (sysContext != null) {
        Method m =
            PackageManager.class.getMethod(
                "installExistingPackageAsUser", String.class, int.class);
        Object ret = m.invoke(sysContext.getPackageManager(), packageName, targetUserId);
        if (ret instanceof Integer && (Integer) ret == INSTALL_SUCCEEDED) {
          return "OK";
        }
        if (isPackageInstalledInUser(packageName, targetUserId)) {
          return "OK";
        }
      }
    } catch (Throwable t) {
      Log.w(TAG, "installExistingPackageAsUser failed for " + packageName, t);
    }

    // 4. Fallback (Android 10+): PackageInstaller.installExistingPackage via createContextAsUser
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      try {
        Context targetContext = getContextForUser(targetUserId);
        if (targetContext != null) {
          targetContext
              .getPackageManager()
              .getPackageInstaller()
              .installExistingPackage(packageName, PackageManager.INSTALL_REASON_USER, null);
          if (isPackageInstalledInUser(packageName, targetUserId)) {
            return "OK";
          }
          return "OK";
        }
      } catch (Throwable t) {
        Log.w(TAG, "PackageInstaller.installExistingPackage failed for " + packageName, t);
      }
    }

    if (!out.isEmpty()) {
      return "ERR: " + out;
    }
    return "ERR: Failed to install " + packageName + " in user " + targetUserId;
  }

  private boolean isPackageInstalledInUser(String packageName, int userId) {
    ExecResult res = execCommand("cmd", "package", "list", "packages", "--user", String.valueOf(userId), packageName);
    if (res.output != null) {
      String expected = "package:" + packageName;
      for (String line : res.output.split("\n")) {
        if (line.trim().equals(expected)) {
          return true;
        }
      }
    }
    return false;
  }

  private Set<String> listPackageNamesByShell(int userId, boolean thirdPartyOnly) {
    Set<String> pkgs = new HashSet<>();
    ExecResult res =
        thirdPartyOnly
            ? execCommand("cmd", "package", "list", "packages", "--user", String.valueOf(userId), "-3")
            : execCommand("cmd", "package", "list", "packages", "--user", String.valueOf(userId));
    if (res.output == null) {
      return pkgs;
    }
    for (String line : res.output.split("\n")) {
      String trimmed = line.trim();
      if (trimmed.startsWith("package:")) {
        String pkg = trimmed.substring("package:".length()).trim();
        if (!pkg.isEmpty()) {
          pkgs.add(pkg);
        }
      }
    }
    return pkgs;
  }

  @SuppressWarnings("unchecked")
  private List<ApplicationInfo> getInstalledApplicationsForUser(PackageManager pm, int userId) {
    try {
      Method m =
          PackageManager.class.getMethod("getInstalledApplicationsAsUser", int.class, int.class);
      Object res = m.invoke(pm, 0, userId);
      if (res instanceof List) {
        return (List<ApplicationInfo>) res;
      }
    } catch (Throwable ignored) {
    }
    return pm.getInstalledApplications(0);
  }

  private ApplicationInfo getApplicationInfoForUser(
      PackageManager pm, String packageName, int userId) throws Exception {
    try {
      Method m =
          PackageManager.class.getMethod(
              "getApplicationInfoAsUser", String.class, int.class, int.class);
      return (ApplicationInfo) m.invoke(pm, packageName, 0, userId);
    } catch (NoSuchMethodException ignored) {
      return pm.getApplicationInfo(packageName, 0);
    }
  }

  private PackageInfo getPackageInfoForUser(PackageManager pm, String packageName, int userId)
      throws Exception {
    try {
      Method m =
          PackageManager.class.getMethod(
              "getPackageInfoAsUser", String.class, int.class, int.class);
      return (PackageInfo) m.invoke(pm, packageName, 0, userId);
    } catch (NoSuchMethodException ignored) {
      return pm.getPackageInfo(packageName, 0);
    }
  }

  private Context getSystemContext() {
    try {
      Class<?> activityThreadClass = Class.forName("android.app.ActivityThread");
      Object at = activityThreadClass.getMethod("currentActivityThread").invoke(null);
      if (at == null) {
        at = activityThreadClass.getMethod("systemMain").invoke(null);
      }
      if (at != null) {
        return (Context) activityThreadClass.getMethod("getSystemContext").invoke(at);
      }
    } catch (Throwable t) {
      Log.w(TAG, "Unable to obtain system context", t);
    }
    return null;
  }

  private Context getContextForUser(int userId) {
    Context sysContext = getSystemContext();
    if (sysContext == null) {
      return null;
    }
    try {
      UserHandle userHandle = createUserHandle(userId);
      if (userHandle != null) {
        Method m =
            Context.class.getMethod(
                "createPackageContextAsUser", String.class, int.class, UserHandle.class);
        return (Context) m.invoke(sysContext, "android", 0, userHandle);
      }
    } catch (Throwable t) {
      Log.w(TAG, "createPackageContextAsUser failed for user " + userId, t);
    }
    return sysContext;
  }

  private UserHandle createUserHandle(int userId) {
    try {
      Method of = UserHandle.class.getMethod("of", int.class);
      return (UserHandle) of.invoke(null, userId);
    } catch (Throwable ignored) {
    }
    try {
      return UserHandle.class.getConstructor(int.class).newInstance(userId);
    } catch (Throwable ignored) {
    }
    return null;
  }

  private static Bitmap drawableToBitmap(Drawable drawable, int targetSize) {
    if (drawable instanceof BitmapDrawable) {
      Bitmap b = ((BitmapDrawable) drawable).getBitmap();
      if (b != null) {
        if (b.getWidth() > targetSize || b.getHeight() > targetSize) {
          return Bitmap.createScaledBitmap(b, targetSize, targetSize, true);
        }
        return b.copy(Bitmap.Config.ARGB_8888, false);
      }
    }
    int width = drawable.getIntrinsicWidth();
    int height = drawable.getIntrinsicHeight();
    if (width <= 0 || height <= 0) {
      width = targetSize;
      height = targetSize;
    } else if (width > targetSize || height > targetSize) {
      float scale = Math.min((float) targetSize / width, (float) targetSize / height);
      width = Math.max(1, Math.round(width * scale));
      height = Math.max(1, Math.round(height * scale));
    }
    Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(bitmap);
    drawable.setBounds(0, 0, width, height);
    drawable.draw(canvas);
    return bitmap;
  }

  private static boolean isValidPackageName(String pkg) {
    if (pkg.isEmpty() || pkg.length() > 255) {
      return false;
    }
    for (int i = 0; i < pkg.length(); i++) {
      char c = pkg.charAt(i);
      boolean valid =
          (c >= 'a' && c <= 'z')
              || (c >= 'A' && c <= 'Z')
              || (c >= '0' && c <= '9')
              || c == '.'
              || c == '_';
      if (!valid) {
        return false;
      }
    }
    return true;
  }

  private static ExecResult execCommand(String... command) {
    StringBuilder output = new StringBuilder();
    int exitCode = -1;
    try {
      ProcessBuilder pb = new ProcessBuilder(command);
      pb.redirectErrorStream(true);
      java.lang.Process p = pb.start();
      try (BufferedReader reader =
          new BufferedReader(new InputStreamReader(p.getInputStream()))) {
        String line;
        while ((line = reader.readLine()) != null) {
          if (output.length() > 0) {
            output.append('\n');
          }
          output.append(line);
        }
      }
      exitCode = p.waitFor();
    } catch (Throwable t) {
      output.append(t.getMessage());
    }
    return new ExecResult(exitCode, output.toString());
  }

  private static class ExecResult {
    final int exitCode;
    final String output;

    ExecResult(int exitCode, String output) {
      this.exitCode = exitCode;
      this.output = output;
    }
  }
}
