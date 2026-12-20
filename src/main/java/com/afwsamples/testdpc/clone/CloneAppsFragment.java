package com.afwsamples.testdpc.clone;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Fragment;
import android.app.ProgressDialog;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;
import android.os.RemoteException;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.afwsamples.testdpc.DeviceAdminReceiver;
import com.afwsamples.testdpc.R;
import com.afwsamples.testdpc.common.Util;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import rikka.shizuku.Shizuku;

/**
 * Fragment allowing the user to browse apps installed on the personal profile (user 0) and clone
 * one or more selected apps into the work profile using Shizuku (with Profile Owner API fallback).
 */
public class CloneAppsFragment extends Fragment {
  public static final String FRAGMENT_TAG = "CloneAppsFragment";
  private static final String TAG = "CloneAppsFragment";
  private static final int SHIZUKU_PERMISSION_REQUEST_CODE = 1001;
  private static final int PER_USER_RANGE = 100000;

  private TextView mStatusTitle;
  private TextView mStatusDesc;
  private Button mShizukuActionButton;
  private Button mManualCloneButton;
  private EditText mSearchInput;
  private CheckBox mShowSystemCheckBox;
  private CheckBox mHideInstalledCheckBox;
  private Button mSelectAllButton;
  private Button mClearSelectionButton;
  private Button mCloneSelectedButton;
  private ProgressBar mLoadingProgress;
  private TextView mEmptyText;
  private RecyclerView mRecyclerView;

  private CloneAppsAdapter mAdapter;
  private ExecutorService mWorkExecutor;
  private ExecutorService mIconExecutor;

  private IPrivilegedCloneService mCloneService;
  private Shizuku.UserServiceArgs mUserServiceArgs;
  private boolean mIsServiceBound = false;
  private boolean mIsBinding = false;
  private int mTargetUserId = -1;
  private int mSourceUserId = 0;

  private final Shizuku.OnRequestPermissionResultListener mPermissionListener =
      (requestCode, grantResult) -> {
        if (requestCode == SHIZUKU_PERMISSION_REQUEST_CODE) {
          if (grantResult == PackageManager.PERMISSION_GRANTED) {
            bindShizukuService();
          } else {
            updateShizukuUi(false, getString(R.string.clone_shizuku_denied));
          }
        }
      };

  private final Shizuku.OnBinderReceivedListener mBinderReceivedListener =
      () -> runOnUiThreadSafe(this::checkShizukuAndConnect);

  private final Shizuku.OnBinderDeadListener mBinderDeadListener =
      () ->
          runOnUiThreadSafe(
              () -> {
                mCloneService = null;
                mIsServiceBound = false;
                mIsBinding = false;
                updateShizukuUi(false, getString(R.string.clone_shizuku_not_running));
              });

  private final ServiceConnection mServiceConnection =
      new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
          mIsBinding = false;
          if (binder == null || !binder.pingBinder()) {
            updateShizukuUi(false, getString(R.string.clone_shizuku_not_running));
            return;
          }
          mCloneService = IPrivilegedCloneService.Stub.asInterface(binder);
          mIsServiceBound = true;
          onPrivilegedServiceReady();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
          mCloneService = null;
          mIsServiceBound = false;
          mIsBinding = false;
        }
      };

  @Override
  public View onCreateView(
      LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
    View view = inflater.inflate(R.layout.fragment_clone_apps, container, false);

    mStatusTitle = view.findViewById(R.id.clone_status_title);
    mStatusDesc = view.findViewById(R.id.clone_status_desc);
    mShizukuActionButton = view.findViewById(R.id.clone_shizuku_action_btn);
    mManualCloneButton = view.findViewById(R.id.clone_manual_btn);
    mSearchInput = view.findViewById(R.id.clone_search_input);
    mShowSystemCheckBox = view.findViewById(R.id.clone_show_system);
    mHideInstalledCheckBox = view.findViewById(R.id.clone_hide_installed);
    mSelectAllButton = view.findViewById(R.id.clone_select_all_btn);
    mClearSelectionButton = view.findViewById(R.id.clone_clear_btn);
    mCloneSelectedButton = view.findViewById(R.id.clone_selected_btn);
    mLoadingProgress = view.findViewById(R.id.clone_loading_progress);
    mEmptyText = view.findViewById(R.id.clone_empty_text);
    mRecyclerView = view.findViewById(R.id.clone_apps_list);

    mWorkExecutor = Executors.newSingleThreadExecutor();
    mIconExecutor = Executors.newFixedThreadPool(3);

    mAdapter =
        new CloneAppsAdapter(
            getActivity(),
            mIconExecutor,
            selectedCount -> {
              mCloneSelectedButton.setEnabled(selectedCount > 0);
              mCloneSelectedButton.setText(
                  selectedCount > 0
                      ? getString(R.string.clone_selected_count_btn, selectedCount)
                      : getString(R.string.clone_selected_btn));
            });
    mAdapter.setIconLoader(
        pkg -> {
          IPrivilegedCloneService svc = mCloneService;
          if (svc == null) {
            return null;
          }
          try {
            return svc.getAppIcon(pkg, mSourceUserId);
          } catch (RemoteException e) {
            return null;
          }
        });

    mRecyclerView.setLayoutManager(new LinearLayoutManager(getActivity()));
    mRecyclerView.setAdapter(mAdapter);

    mShizukuActionButton.setOnClickListener(v -> onShizukuActionClick());
    mManualCloneButton.setOnClickListener(v -> showManualCloneDialog());
    mSelectAllButton.setOnClickListener(v -> mAdapter.selectAllVisible());
    mClearSelectionButton.setOnClickListener(v -> mAdapter.clearSelection());
    mCloneSelectedButton.setOnClickListener(v -> cloneSelectedApps());

    mSearchInput.addTextChangedListener(
        new TextWatcher() {
          @Override
          public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

          @Override
          public void onTextChanged(CharSequence s, int start, int before, int count) {
            mAdapter.setSearchQuery(s.toString());
            updateEmptyState();
          }

          @Override
          public void afterTextChanged(Editable s) {}
        });

    mShowSystemCheckBox.setOnCheckedChangeListener(
        (buttonView, isChecked) -> {
          if (mCloneService != null) {
            loadAppsFromShizuku();
          }
        });

    mHideInstalledCheckBox.setOnCheckedChangeListener(
        (buttonView, isChecked) -> {
          mAdapter.setHideInstalled(isChecked);
          updateEmptyState();
        });

    mTargetUserId = Util.isManagedProfile(getActivity()) ? getMyUserId() : -1;

    Shizuku.addRequestPermissionResultListener(mPermissionListener);
    Shizuku.addBinderReceivedListenerSticky(mBinderReceivedListener);
    Shizuku.addBinderDeadListener(mBinderDeadListener);

    checkShizukuAndConnect();
    return view;
  }

  @Override
  public void onResume() {
    super.onResume();
    if (getActivity() != null && getActivity().getActionBar() != null) {
      getActivity().getActionBar().setTitle(R.string.clone_apps_title);
    }
  }

  @Override
  public void onDestroyView() {
    Shizuku.removeRequestPermissionResultListener(mPermissionListener);
    Shizuku.removeBinderReceivedListener(mBinderReceivedListener);
    Shizuku.removeBinderDeadListener(mBinderDeadListener);
    unbindShizukuService();
    if (mWorkExecutor != null) {
      mWorkExecutor.shutdownNow();
    }
    if (mIconExecutor != null) {
      mIconExecutor.shutdownNow();
    }
    super.onDestroyView();
  }

  private void checkShizukuAndConnect() {
    if (!isAdded()) {
      return;
    }
    try {
      if (!Shizuku.pingBinder()) {
        updateShizukuUi(false, getString(R.string.clone_shizuku_not_running));
        return;
      }
      if (Shizuku.isPreV11()) {
        updateShizukuUi(false, getString(R.string.clone_shizuku_outdated));
        return;
      }
      if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
        bindShizukuService();
      } else {
        updateShizukuUi(true, getString(R.string.clone_shizuku_permission_needed));
      }
    } catch (Throwable t) {
      Log.w(TAG, "Shizuku check failed", t);
      updateShizukuUi(false, getString(R.string.clone_shizuku_not_running));
    }
  }

  private void onShizukuActionClick() {
    try {
      if (!Shizuku.pingBinder()) {
        Toast.makeText(getActivity(), R.string.clone_shizuku_not_running, Toast.LENGTH_LONG).show();
        return;
      }
      if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
        if (Shizuku.shouldShowRequestPermissionRationale()) {
          new AlertDialog.Builder(getActivity())
              .setTitle(R.string.clone_shizuku_title)
              .setMessage(R.string.clone_shizuku_permission_needed)
              .setPositiveButton(android.R.string.ok, null)
              .show();
          return;
        }
        Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE);
      } else if (!mIsServiceBound) {
        bindShizukuService();
      } else {
        loadAppsFromShizuku();
      }
    } catch (Throwable t) {
      updateShizukuUi(false, getString(R.string.clone_shizuku_not_running));
    }
  }

  private void bindShizukuService() {
    if (mIsServiceBound || mIsBinding || !isAdded()) {
      return;
    }
    mIsBinding = true;
    mStatusTitle.setText(R.string.clone_status_connecting);
    mStatusDesc.setText(R.string.clone_status_connecting_desc);
    mShizukuActionButton.setVisibility(View.GONE);
    mLoadingProgress.setVisibility(View.VISIBLE);

    Context ctx = getActivity();
    mUserServiceArgs =
        new Shizuku.UserServiceArgs(new ComponentName(ctx, PrivilegedCloneService.class))
            .daemon(false)
            .processNameSuffix("clone_service")
            .debuggable(false)
            .version(1);
    try {
      Shizuku.bindUserService(mUserServiceArgs, mServiceConnection);
    } catch (Throwable t) {
      mIsBinding = false;
      mLoadingProgress.setVisibility(View.GONE);
      Log.e(TAG, "Failed to bind Shizuku UserService", t);
      updateShizukuUi(false, getString(R.string.clone_shizuku_bind_failed, t.getMessage()));
    }
  }

  private void unbindShizukuService() {
    if (mUserServiceArgs != null && mIsServiceBound) {
      try {
        Shizuku.unbindUserService(mUserServiceArgs, mServiceConnection, true);
      } catch (Throwable ignored) {
      }
    }
    mCloneService = null;
    mIsServiceBound = false;
    mIsBinding = false;
  }

  private void onPrivilegedServiceReady() {
    if (!isAdded() || mCloneService == null) {
      return;
    }
    mWorkExecutor.execute(
        () -> {
          try {
            int uid = mCloneService.getUid();
            if (mTargetUserId < 0) {
              mTargetUserId = mCloneService.detectWorkProfileUserId();
            }
            String modeLabel = uid == 0 ? "Root (uid 0)" : "ADB / Shizuku (uid " + uid + ")";
            runOnUiThreadSafe(
                () -> {
                  if (mTargetUserId < 0) {
                    mLoadingProgress.setVisibility(View.GONE);
                    mStatusTitle.setText(R.string.clone_no_work_profile_title);
                    mStatusDesc.setText(R.string.clone_no_work_profile_desc);
                    mShizukuActionButton.setText(R.string.clone_refresh);
                    mShizukuActionButton.setVisibility(View.VISIBLE);
                  } else {
                    mStatusTitle.setText(getString(R.string.clone_status_ready, modeLabel));
                    mStatusDesc.setText(
                        getString(R.string.clone_status_ready_desc, mSourceUserId, mTargetUserId));
                    mShizukuActionButton.setText(R.string.clone_refresh);
                    mShizukuActionButton.setVisibility(View.VISIBLE);
                    loadAppsFromShizuku();
                  }
                });
          } catch (RemoteException e) {
            runOnUiThreadSafe(
                () ->
                    updateShizukuUi(
                        false, getString(R.string.clone_shizuku_bind_failed, e.getMessage())));
          }
        });
  }

  private void loadAppsFromShizuku() {
    if (mCloneService == null || mTargetUserId < 0 || !isAdded()) {
      return;
    }
    final boolean includeSystem = mShowSystemCheckBox.isChecked();
    mLoadingProgress.setVisibility(View.VISIBLE);
    mEmptyText.setVisibility(View.GONE);
    mWorkExecutor.execute(
        () -> {
          try {
            List<CloneAppInfo> apps =
                mCloneService.listApps(mSourceUserId, mTargetUserId, includeSystem);
            runOnUiThreadSafe(
                () -> {
                  mLoadingProgress.setVisibility(View.GONE);
                  mAdapter.setApps(apps);
                  updateEmptyState();
                });
          } catch (RemoteException e) {
            runOnUiThreadSafe(
                () -> {
                  mLoadingProgress.setVisibility(View.GONE);
                  Toast.makeText(
                          getActivity(),
                          getString(R.string.clone_load_failed, e.getMessage()),
                          Toast.LENGTH_LONG)
                      .show();
                });
          }
        });
  }

  private void cloneSelectedApps() {
    List<String> selected = mAdapter.getSelectedPackages();
    if (selected.isEmpty() || mCloneService == null || mTargetUserId < 0) {
      return;
    }
    final int total = selected.size();
    final ProgressDialog progressDialog = new ProgressDialog(getActivity());
    progressDialog.setTitle(R.string.clone_progress_title);
    progressDialog.setMessage(getString(R.string.clone_progress_message, 0, total));
    progressDialog.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
    progressDialog.setMax(total);
    progressDialog.setCancelable(false);
    progressDialog.show();

    mWorkExecutor.execute(
        () -> {
          int successCount = 0;
          int alreadyCount = 0;
          List<String> failures = new ArrayList<>();

          for (int i = 0; i < total; i++) {
            final String pkg = selected.get(i);
            final int step = i + 1;
            runOnUiThreadSafe(
                () -> {
                  progressDialog.setProgress(step);
                  progressDialog.setMessage(
                      getString(R.string.clone_progress_item, step, total, pkg));
                });

            try {
              String res = mCloneService.clonePackage(pkg, mTargetUserId);
              if ("OK".equals(res)) {
                successCount++;
              } else if ("ALREADY_INSTALLED".equals(res)) {
                alreadyCount++;
              } else {
                failures.add(pkg + ": " + res);
              }
            } catch (RemoteException e) {
              failures.add(pkg + ": " + e.getMessage());
            }
          }

          final int fSuccess = successCount;
          final int fAlready = alreadyCount;
          runOnUiThreadSafe(
              () -> {
                progressDialog.dismiss();
                showCloneResultDialog(fSuccess, fAlready, failures);
                loadAppsFromShizuku();
              });
        });
  }

  private void showCloneResultDialog(int successCount, int alreadyCount, List<String> failures) {
    if (!isAdded()) {
      return;
    }
    StringBuilder msg = new StringBuilder();
    msg.append(getString(R.string.clone_result_success, successCount));
    if (alreadyCount > 0) {
      msg.append("\n").append(getString(R.string.clone_result_already, alreadyCount));
    }
    if (!failures.isEmpty()) {
      msg.append("\n").append(getString(R.string.clone_result_failed, failures.size()));
      msg.append("\n\n");
      int limit = Math.min(failures.size(), 10);
      for (int i = 0; i < limit; i++) {
        msg.append("• ").append(failures.get(i)).append("\n");
      }
      if (failures.size() > limit) {
        msg.append("… (+").append(failures.size() - limit).append(")");
      }
    }
    new AlertDialog.Builder(getActivity())
        .setTitle(R.string.clone_result_title)
        .setMessage(msg.toString().trim())
        .setPositiveButton(android.R.string.ok, null)
        .show();
  }

  private void showManualCloneDialog() {
    Activity activity = getActivity();
    if (activity == null) {
      return;
    }
    LinearLayout inputContainer =
        (LinearLayout) activity.getLayoutInflater().inflate(R.layout.simple_edittext, null);
    EditText editText = inputContainer.findViewById(R.id.input);
    editText.setHint(R.string.package_name_hints);

    new AlertDialog.Builder(activity)
        .setTitle(R.string.clone_manual_btn)
        .setMessage(R.string.clone_manual_desc)
        .setView(inputContainer)
        .setPositiveButton(
            android.R.string.ok,
            (dialog, which) -> {
              String pkg = editText.getText().toString().trim();
              if (pkg.isEmpty()) {
                return;
              }
              if (mCloneService != null && mTargetUserId >= 0) {
                mWorkExecutor.execute(
                    () -> {
                      try {
                        String res = mCloneService.clonePackage(pkg, mTargetUserId);
                        runOnUiThreadSafe(
                            () -> {
                              Toast.makeText(activity, pkg + ": " + res, Toast.LENGTH_LONG).show();
                              loadAppsFromShizuku();
                            });
                      } catch (RemoteException e) {
                        runOnUiThreadSafe(
                            () ->
                                Toast.makeText(
                                        activity, "Error: " + e.getMessage(), Toast.LENGTH_LONG)
                                    .show());
                      }
                    });
              } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                  && Util.isManagedProfileOwner(activity)) {
                DevicePolicyManager dpm =
                    (DevicePolicyManager) activity.getSystemService(Context.DEVICE_POLICY_SERVICE);
                ComponentName admin = DeviceAdminReceiver.getComponentName(activity);
                boolean ok = dpm.installExistingPackage(admin, pkg);
                Toast.makeText(
                        activity,
                        ok ? R.string.install_existing_packages_success_msg : R.string.clone_dpm_failed,
                        Toast.LENGTH_LONG)
                    .show();
              } else {
                Toast.makeText(activity, R.string.clone_shizuku_not_running, Toast.LENGTH_LONG)
                    .show();
              }
            })
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  private void updateShizukuUi(boolean canRequestPermission, String description) {
    if (!isAdded()) {
      return;
    }
    mLoadingProgress.setVisibility(View.GONE);
    mStatusTitle.setText(
        canRequestPermission
            ? R.string.clone_status_permission_needed
            : R.string.clone_status_unavailable);
    mStatusDesc.setText(description);
    mShizukuActionButton.setText(
        canRequestPermission ? R.string.clone_grant_shizuku_btn : R.string.clone_retry_btn);
    mShizukuActionButton.setVisibility(View.VISIBLE);
    updateEmptyState();
  }

  private void updateEmptyState() {
    if (!isAdded()) {
      return;
    }
    if (mLoadingProgress.getVisibility() == View.VISIBLE) {
      mEmptyText.setVisibility(View.GONE);
      return;
    }
    if (mAdapter.getVisibleCount() == 0) {
      mEmptyText.setText(
          mCloneService != null ? R.string.clone_empty_list : R.string.clone_empty_need_shizuku);
      mEmptyText.setVisibility(View.VISIBLE);
    } else {
      mEmptyText.setVisibility(View.GONE);
    }
  }

  private int getMyUserId() {
    return Process.myUid() / PER_USER_RANGE;
  }

  private void runOnUiThreadSafe(Runnable action) {
    Activity activity = getActivity();
    if (activity != null && isAdded()) {
      activity.runOnUiThread(
          () -> {
            if (isAdded()) {
              action.run();
            }
          });
    }
  }
}
