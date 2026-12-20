package com.afwsamples.testdpc.clone;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.afwsamples.testdpc.R;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;

/** RecyclerView adapter displaying personal profile apps with multi-select checkboxes. */
public class CloneAppsAdapter extends RecyclerView.Adapter<CloneAppsAdapter.ViewHolder> {

  public interface IconLoader {
    byte[] loadIconBytes(String packageName);
  }

  public interface OnSelectionChangedListener {
    void onSelectionChanged(int selectedCount);
  }

  private final List<CloneAppInfo> mAllApps = new ArrayList<>();
  private final List<CloneAppInfo> mFilteredApps = new ArrayList<>();
  private final Set<String> mSelectedPackages = new HashSet<>();
  private final LruCache<String, Bitmap> mIconCache = new LruCache<>(160);
  private final ExecutorService mIconExecutor;
  private final Handler mMainHandler = new Handler(Looper.getMainLooper());
  private final OnSelectionChangedListener mSelectionListener;
  private final Context mContext;

  private IconLoader mIconLoader;
  private String mSearchQuery = "";
  private boolean mHideInstalled = false;

  public CloneAppsAdapter(
      Context context, ExecutorService iconExecutor, OnSelectionChangedListener listener) {
    mContext = context;
    mIconExecutor = iconExecutor;
    mSelectionListener = listener;
  }

  public void setIconLoader(IconLoader loader) {
    mIconLoader = loader;
  }

  public void setApps(List<CloneAppInfo> apps) {
    mAllApps.clear();
    if (apps != null) {
      mAllApps.addAll(apps);
    }
    // Remove selections that are no longer valid or already installed
    Set<String> validSelectable = new HashSet<>();
    for (CloneAppInfo app : mAllApps) {
      if (!app.alreadyInstalled) {
        validSelectable.add(app.packageName);
      }
    }
    mSelectedPackages.retainAll(validSelectable);
    applyFilter();
    notifySelectionChanged();
  }

  public void setSearchQuery(String query) {
    mSearchQuery = query != null ? query.trim().toLowerCase(Locale.US) : "";
    applyFilter();
  }

  public void setHideInstalled(boolean hideInstalled) {
    mHideInstalled = hideInstalled;
    applyFilter();
  }

  public void selectAllVisible() {
    for (CloneAppInfo app : mFilteredApps) {
      if (!app.alreadyInstalled) {
        mSelectedPackages.add(app.packageName);
      }
    }
    notifyDataSetChanged();
    notifySelectionChanged();
  }

  public void clearSelection() {
    mSelectedPackages.clear();
    notifyDataSetChanged();
    notifySelectionChanged();
  }

  public List<String> getSelectedPackages() {
    return new ArrayList<>(mSelectedPackages);
  }

  public int getSelectedCount() {
    return mSelectedPackages.size();
  }

  public int getVisibleCount() {
    return mFilteredApps.size();
  }

  private void applyFilter() {
    mFilteredApps.clear();
    for (CloneAppInfo app : mAllApps) {
      if (mHideInstalled && app.alreadyInstalled) {
        continue;
      }
      if (!mSearchQuery.isEmpty()) {
        String label = app.label.toLowerCase(Locale.US);
        String pkg = app.packageName.toLowerCase(Locale.US);
        if (!label.contains(mSearchQuery) && !pkg.contains(mSearchQuery)) {
          continue;
        }
      }
      mFilteredApps.add(app);
    }
    notifyDataSetChanged();
  }

  private void notifySelectionChanged() {
    if (mSelectionListener != null) {
      mSelectionListener.onSelectionChanged(mSelectedPackages.size());
    }
  }

  @NonNull
  @Override
  public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
    View view =
        LayoutInflater.from(parent.getContext()).inflate(R.layout.item_clone_app, parent, false);
    return new ViewHolder(view);
  }

  @Override
  public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
    CloneAppInfo app = mFilteredApps.get(position);
    holder.appLabel.setText(app.label);
    String subtitle =
        app.versionName.isEmpty() ? app.packageName : app.packageName + " • v" + app.versionName;
    holder.appPackage.setText(subtitle);

    StringBuilder badgeText = new StringBuilder();
    if (app.alreadyInstalled) {
      badgeText.append(mContext.getString(R.string.clone_app_installed_badge));
    }
    if (app.isSystem) {
      if (badgeText.length() > 0) {
        badgeText.append(" • ");
      }
      badgeText.append(mContext.getString(R.string.clone_app_system_badge));
    }
    if (badgeText.length() > 0) {
      holder.appBadge.setText(badgeText.toString());
      holder.appBadge.setVisibility(View.VISIBLE);
    } else {
      holder.appBadge.setVisibility(View.GONE);
    }

    holder.checkBox.setOnCheckedChangeListener(null);
    holder.checkBox.setEnabled(!app.alreadyInstalled);
    holder.checkBox.setChecked(mSelectedPackages.contains(app.packageName));
    holder.itemView.setAlpha(app.alreadyInstalled ? 0.6f : 1.0f);

    View.OnClickListener toggleListener =
        v -> {
          if (app.alreadyInstalled) {
            return;
          }
          if (mSelectedPackages.contains(app.packageName)) {
            mSelectedPackages.remove(app.packageName);
            holder.checkBox.setChecked(false);
          } else {
            mSelectedPackages.add(app.packageName);
            holder.checkBox.setChecked(true);
          }
          notifySelectionChanged();
        };
    holder.itemView.setOnClickListener(toggleListener);
    holder.checkBox.setOnClickListener(toggleListener);

    // Lazy icon loading with memory cache
    holder.appIcon.setTag(app.packageName);
    Bitmap cached = mIconCache.get(app.packageName);
    if (cached != null) {
      holder.appIcon.setImageBitmap(cached);
    } else {
      holder.appIcon.setImageResource(android.R.drawable.sym_def_app_icon);
      final String pkg = app.packageName;
      final IconLoader loader = mIconLoader;
      if (loader != null && !mIconExecutor.isShutdown()) {
        mIconExecutor.execute(
            () -> {
              byte[] bytes = loader.loadIconBytes(pkg);
              if (bytes != null && bytes.length > 0) {
                Bitmap decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                if (decoded != null) {
                  mIconCache.put(pkg, decoded);
                  mMainHandler.post(
                      () -> {
                        if (pkg.equals(holder.appIcon.getTag())) {
                          holder.appIcon.setImageBitmap(decoded);
                        }
                      });
                }
              }
            });
      }
    }
  }

  @Override
  public int getItemCount() {
    return mFilteredApps.size();
  }

  static class ViewHolder extends RecyclerView.ViewHolder {
    final ImageView appIcon;
    final TextView appLabel;
    final TextView appPackage;
    final TextView appBadge;
    final CheckBox checkBox;

    ViewHolder(View itemView) {
      super(itemView);
      appIcon = itemView.findViewById(R.id.clone_app_icon);
      appLabel = itemView.findViewById(R.id.clone_app_label);
      appPackage = itemView.findViewById(R.id.clone_app_package);
      appBadge = itemView.findViewById(R.id.clone_app_badge);
      checkBox = itemView.findViewById(R.id.clone_app_checkbox);
    }
  }
}
