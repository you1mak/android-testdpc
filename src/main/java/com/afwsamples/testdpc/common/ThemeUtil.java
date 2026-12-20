package com.afwsamples.testdpc.common;

import android.content.Context;
import com.afwsamples.testdpc.R;

/** Common utility functions for Theming. */
public final class ThemeUtil {
  public static void setTheme(Context context, String themeName) {
    context.setTheme(R.style.AppTheme);
  }
}
