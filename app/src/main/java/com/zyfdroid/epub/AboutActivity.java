package com.zyfdroid.epub;

import android.content.Intent;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.ColorUtils;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.zyfdroid.epub.utils.SpUtils;

/**
 * Native Material 3 about screen.  The complete third-party licence notices are still read from
 * the bundled about HTML page and shown in a scrollable dialog.
 */
public class AboutActivity extends AppCompatActivity {

    private static final String SOURCE_URL = "https://github.com/ZYFDroid/epub-android";
    private static final String AUTHOR_URL = "https://github.com/ZYFDroid";
    private static final String THANKS_URL = "https://github.com/JJput/epub";

    private MaterialToolbar toolbar;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        boolean eink = SpUtils.getInstance(this).getEinkMode();
        if (eink) {
            setTheme(R.style.Theme_EPUBium_Eink);
        }
        super.onCreate(savedInstanceState);
        if (!eink) {
            DynamicColors.applyToActivityIfAvailable(this);
        }
        setContentView(R.layout.activity_about);

        toolbar = findViewById(R.id.titAbout);
        setSupportActionBar(toolbar);
        ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
            actionBar.setTitle(R.string.about);
        }
        applySystemBars();

        TextView txtVersion = findViewById(R.id.txtVersion);
        txtVersion.setText(getString(R.string.about_version, getVersionName()));

        findViewById(R.id.rowSource).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openUrl(SOURCE_URL);
            }
        });
        findViewById(R.id.rowAuthor).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openUrl(AUTHOR_URL);
            }
        });
        findViewById(R.id.rowThanks).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openUrl(THANKS_URL);
            }
        });
        findViewById(R.id.rowLicense).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showLicenseDialog();
            }
        });
    }

    private String getVersionName() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            return info.versionName == null ? "" : info.versionName;
        } catch (Exception e) {
            return "";
        }
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(this, R.string.open_no_external, Toast.LENGTH_SHORT).show();
        }
    }

    private void showLicenseDialog() {
        final WebView web = new WebView(this);
        web.setBackgroundColor(Color.WHITE);
        web.getSettings().setUseWideViewPort(true);
        web.getSettings().setLoadWithOverviewMode(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleLicenseLink(url);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleLicenseLink(request.getUrl().toString());
            }
        });

        int height = (int) (getResources().getDisplayMetrics().heightPixels * 0.62f);
        FrameLayout container = new FrameLayout(this);
        int padding = Math.round(8f * getResources().getDisplayMetrics().density);
        container.setPadding(padding, padding, padding, 0);
        container.addView(web, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, height));

        final androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.about_license_title)
                .setView(container)
                .setPositiveButton(android.R.string.ok, null)
                .create();
        dialog.setOnDismissListener(d -> web.destroy());
        web.loadUrl("file:///android_asset/" + getString(R.string.about_file_name) + ".html");
        dialog.show();
    }

    private boolean handleLicenseLink(String url) {
        Uri uri = Uri.parse(url);
        String scheme = uri.getScheme();
        if ("http".equals(scheme) || "https".equals(scheme)) {
            openUrl(url);
            return true;
        }
        return false;
    }

    private void applySystemBars() {
        int surface = MaterialColors.getColor(toolbar,
                com.google.android.material.R.attr.colorSurface);
        getWindow().setStatusBarColor(surface);
        getWindow().setNavigationBarColor(surface);
        boolean light = ColorUtils.calculateLuminance(surface) > 0.5d;
        View decor = getWindow().getDecorView();
        int flags = decor.getSystemUiVisibility();
        if (light) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
        } else {
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
        }
        decor.setSystemUiVisibility(flags);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
