package com.afwsamples.testdpc.provision;

import static android.app.admin.DevicePolicyManager.EXTRA_PROVISIONING_MODE;
import static android.app.admin.DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import com.afwsamples.testdpc.R;

/**
 * Activity launched by {@link android.app.admin.DevicePolicyManager#ACTION_GET_PROVISIONING_MODE}.
 * Only supports Managed Profile (Work Profile) provisioning.
 */
@SuppressLint("NewApi")
public class GetProvisioningModeActivity extends Activity {

  @Override
  public void onCreate(Bundle icicle) {
    super.onCreate(icicle);
    setContentView(R.layout.activity_get_provisioning_mode);
    findViewById(R.id.po_selection_button).setOnClickListener(this::onPoButtonClick);
  }

  @Override
  public void onBackPressed() {
    setResult(RESULT_CANCELED);
    super.onBackPressed();
  }

  private void onPoButtonClick(View button) {
    final Intent intent = new Intent();
    intent.putExtra(EXTRA_PROVISIONING_MODE, PROVISIONING_MODE_MANAGED_PROFILE);
    setResult(RESULT_OK, intent);
    finish();
  }
}
