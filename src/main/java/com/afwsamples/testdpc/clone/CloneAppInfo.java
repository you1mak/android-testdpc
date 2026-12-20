package com.afwsamples.testdpc.clone;

import android.os.Parcel;
import android.os.Parcelable;
import androidx.annotation.Keep;

/** Lightweight parcelable metadata for an app available to clone into the work profile. */
@Keep
public class CloneAppInfo implements Parcelable {
  public final String packageName;
  public final String label;
  public final String versionName;
  public final boolean isSystem;
  public final boolean alreadyInstalled;

  public CloneAppInfo(
      String packageName,
      String label,
      String versionName,
      boolean isSystem,
      boolean alreadyInstalled) {
    this.packageName = packageName != null ? packageName : "";
    this.label = label != null && !label.isEmpty() ? label : this.packageName;
    this.versionName = versionName != null ? versionName : "";
    this.isSystem = isSystem;
    this.alreadyInstalled = alreadyInstalled;
  }

  protected CloneAppInfo(Parcel in) {
    packageName = in.readString();
    label = in.readString();
    versionName = in.readString();
    isSystem = in.readByte() != 0;
    alreadyInstalled = in.readByte() != 0;
  }

  @Override
  public void writeToParcel(Parcel dest, int flags) {
    dest.writeString(packageName);
    dest.writeString(label);
    dest.writeString(versionName);
    dest.writeByte((byte) (isSystem ? 1 : 0));
    dest.writeByte((byte) (alreadyInstalled ? 1 : 0));
  }

  @Override
  public int describeContents() {
    return 0;
  }

  public static final Creator<CloneAppInfo> CREATOR =
      new Creator<CloneAppInfo>() {
        @Override
        public CloneAppInfo createFromParcel(Parcel in) {
          return new CloneAppInfo(in);
        }

        @Override
        public CloneAppInfo[] newArray(int size) {
          return new CloneAppInfo[size];
        }
      };
}
