package com.zyfdroid.epub.server;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.TrafficStats;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.text.format.Formatter;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ToggleButton;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.zyfdroid.epub.R;

/**
 * Start/stop screen for the embedded web server.
 *
 * <p>The layout is copied from the backup-ftp-server app: one big round toggle in the middle,
 * dashed rings that spin with the traffic, and the reachable addresses at the bottom.  The
 * port/account/mDNS settings moved into a dialog opened from the overflow menu.
 */
public class ServerActivity extends AppCompatActivity {

    private ToggleButton btnToggle;
    private TextView txtIps;
    private TextView txtStatistic;

    private final Handler handler = new Handler();

    private long downBegin = 0;
    private long upBegin = 0;

    private float animation = 0f;
    private View curOuter;
    private View curInner;

    private float rotateU = 0f;
    private float rotateD = 0f;

    private long lastSecond = 0;

    private float vd = 0;
    private float vu = 0;

    private double lsd;
    private double lsu;

    private float dvd;
    private float dvu;

    private long lastU;
    private long lastD;

    /** Last mDNS URL shown; used to repaint the address list when the name gets bound. */
    private String lastMdnsUrl;

    private final Runnable timer = new Runnable() {
        @Override
        public void run() {
            if (isStarted()) {
                refreshMdnsAddress();

                long down = TrafficStats.getUidRxBytes(getApplicationInfo().uid) - downBegin;
                long up = TrafficStats.getUidTxBytes(getApplicationInfo().uid) - upBegin;

                if (lastSecond != System.currentTimeMillis() / 1000) {
                    lastSecond = System.currentTimeMillis() / 1000;
                    txtStatistic.setText("↓ " + Formatter.formatFileSize(ServerActivity.this, down - lastD)
                            + "/s  ↑ " + Formatter.formatFileSize(ServerActivity.this, up - lastU) + "/s");
                    lastU = up;
                    lastD = down;
                }

                if (animation < 1) {
                    animation += (1 - animation) * 0.1f;
                    if (animation > 1) {
                        animation = 1;
                    }
                }

                double d = (down) / 1048576d * 360 - lsd;
                double u = (-up) / 1048576d * 360 - lsu;
                lsd = (down) / 1048576d * 360;
                lsu = (-up) / 1048576d * 360;

                vd = (float) Math.atan(d);
                vu = (float) Math.atan(u);

                dvd += (vd - dvd) * 0.1f;
                dvu += (vu - dvu) * 0.1f;

                rotateD -= dvd;
                rotateU -= dvu;

                if (rotateD < 0) {
                    rotateD += 360;
                }
                if (rotateU > 360) {
                    rotateU -= 360;
                }

                curInner.setRotation(rotateD);
                curOuter.setRotation(rotateU);
            } else {
                // The server is gone: drop the mDNS line as well.
                if (lastMdnsUrl != null) {
                    lastMdnsUrl = null;
                    updateAddress();
                }

                if (animation > 0) {
                    animation -= (animation) * 0.1f;
                    if (animation < 0) {
                        animation = 0;
                    }
                }
                txtStatistic.setText("");
                txtIps.setElevation(0);
            }
            curInner.setScaleX(animation);
            curInner.setScaleY(animation);
            curOuter.setScaleX(animation);
            curOuter.setScaleY(animation);
            txtIps.setElevation(5 * getResources().getDisplayMetrics().density * animation);
            handler.postDelayed(timer, 16);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_server);
        setTitle(R.string.server);

        ServerPrefs prefs = new ServerPrefs(this);
        prefs.ensureInitialized();

        curInner = findViewById(R.id.cirInner);
        curOuter = findViewById(R.id.cirOuter);
        txtIps = findViewById(R.id.txtIps);
        txtStatistic = findViewById(R.id.txtStatistic);
        btnToggle = findViewById(R.id.btnToggle);

        btnToggle.setChecked(ServerService.isRunning());
        animation = ServerService.isRunning() ? 1 : 0;
        txtStatistic.setKeepScreenOn(ServerService.isRunning());

        btnToggle.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                if (isChecked) {
                    startServer();
                } else {
                    stopServer();
                }
                txtStatistic.setKeepScreenOn(isChecked);
                updateAddress();
            }
        });

        updateAddress();
        handler.postDelayed(timer, 500);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        MenuItem settings = menu.add(R.string.server_settings);
        settings.setOnMenuItemClickListener(new MenuItem.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(@NonNull MenuItem item) {
                showSettingsDialog();
                return true;
            }
        });

        MenuItem open = menu.add(R.string.server_open_web);
        open.setOnMenuItemClickListener(new MenuItem.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(@NonNull MenuItem item) {
                openInBrowser();
                return true;
            }
        });
        return super.onCreateOptionsMenu(menu);
    }

    private boolean isStarted() {
        return ServerService.isRunning();
    }

    private void startServer() {
        if (isStarted()) {
            return;
        }
        startService(new Intent(this, ServerService.class));
        downBegin = TrafficStats.getUidRxBytes(getApplicationInfo().uid);
        upBegin = TrafficStats.getUidTxBytes(getApplicationInfo().uid);
        lastD = 0;
        lastU = 0;
        dvd = 30;
        dvu = -30;
        rotateD = -90f;
        rotateU = 90f;
        // The service stops itself when the socket cannot be bound; tell the user instead of
        // leaving the toggle checked forever.
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!isStarted() && btnToggle.isChecked()) {
                    btnToggle.setChecked(false);
                    Toast.makeText(ServerActivity.this,
                            R.string.server_start_failed_generic,
                            Toast.LENGTH_LONG).show();
                }
                updateAddress();
            }
        }, 1500);
        updateAddress();
    }

    private void stopServer() {
        if (isStarted()) {
            stopService(new Intent(this, ServerService.class));
        }
    }

    private void openInBrowser() {
        if (!isStarted()) {
            Toast.makeText(this, R.string.server_stopped, Toast.LENGTH_SHORT).show();
            return;
        }
        int port = new ServerPrefs(this).getPort();
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("http://127.0.0.1:" + port + "/")));
        } catch (Exception e) {
            Toast.makeText(this, R.string.server_open_web, Toast.LENGTH_SHORT).show();
        }
    }

    /** Repaints the address block and the mDNS status line. */
    private void updateAddress() {
        ServerPrefs prefs = new ServerPrefs(this);
        boolean running = isStarted();
        if (running) {
            // Like the FTP server screen, the mDNS address is part of the address block (it is
            // the first line once registration finishes); a pending/failed registration is
            // appended there as well, so the page keeps its three-element layout.
            StringBuilder text = new StringBuilder(
                    ServerService.buildAddressText(this, prefs.getPort()));
            String extra = mdnsStatusText(prefs);
            if (extra != null && !extra.isEmpty()) {
                text.append('\n').append(extra);
            }
            txtIps.setText(text.toString());
        } else {
            txtIps.setText(R.string.server_stopped);
        }
    }

    private void refreshMdnsAddress() {
        String url = ServerService.getMdnsUrl();
        if (url == null ? lastMdnsUrl != null : !url.equals(lastMdnsUrl)) {
            lastMdnsUrl = url;
            updateAddress();
        }
    }

    /** Extra lines appended to the address block: pending / failed / host name conflict. */
    private String mdnsStatusText(ServerPrefs prefs) {
        if (!prefs.isMdnsEnabled()) {
            return "";
        }
        if (ServerService.getMdnsUrl() != null) {
            return ServerService.getMdnsWarning();
        }
        String error = ServerService.getMdnsError();
        if (error != null) {
            return getString(R.string.server_mdns_failed, error);
        }
        return getString(R.string.server_mdns_pending);
    }

    // ------------------------------------------------------------------ settings dialog

    private void showSettingsDialog() {
        final ServerPrefs prefs = new ServerPrefs(this);
        prefs.ensureInitialized();

        View content = getLayoutInflater().inflate(R.layout.dialog_server_settings, null, false);
        final EditText txtPort = content.findViewById(R.id.txtPort);
        final EditText txtUser = content.findViewById(R.id.txtUser);
        final EditText txtPassword = content.findViewById(R.id.txtPassword);
        final EditText txtMdnsPrefix = content.findViewById(R.id.txtMdnsPrefix);
        final CheckBox chkMdns = content.findViewById(R.id.chkMdns);
        View txtDefaultAccount = content.findViewById(R.id.txtDefaultAccount);

        txtPort.setText(String.valueOf(prefs.getPort()));
        txtUser.setText(prefs.getUsername());
        txtMdnsPrefix.setText(prefs.getMdnsPrefix());
        chkMdns.setChecked(prefs.isMdnsEnabled());
        if (!isDefaultPassword(prefs)) {
            txtDefaultAccount.setVisibility(View.GONE);
        }

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.server_settings)
                .setView(content)
                .setPositiveButton(android.R.string.ok, null)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.show();

        // Take over the positive button so invalid input keeps the dialog open.
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (applySettings(prefs, txtPort, txtUser, txtPassword, txtMdnsPrefix, chkMdns)) {
                    dialog.dismiss();
                }
            }
        });
    }

    private boolean applySettings(ServerPrefs prefs, EditText txtPort,
                                  EditText txtUser, EditText txtPassword, EditText txtMdnsPrefix,
                                  CheckBox chkMdns) {
        int port;
        try {
            port = Integer.parseInt(txtPort.getText().toString().trim());
        } catch (Exception e) {
            Toast.makeText(this, R.string.server_invalid_port, Toast.LENGTH_SHORT).show();
            return false;
        }
        if (port < ServerPrefs.MIN_PORT || port > ServerPrefs.MAX_PORT) {
            Toast.makeText(this, R.string.server_invalid_port, Toast.LENGTH_SHORT).show();
            return false;
        }
        String username = txtUser.getText().toString().trim();
        if (username.isEmpty()) {
            Toast.makeText(this, R.string.server_invalid_username, Toast.LENGTH_SHORT).show();
            return false;
        }
        String prefix = txtMdnsPrefix.getText().toString().trim();
        String prefixError = ServerPrefs.validatePrefix(prefix);
        if (prefixError != null) {
            Toast.makeText(this, prefixError, Toast.LENGTH_SHORT).show();
            return false;
        }
        String password = txtPassword.getText().toString();

        boolean portChanged = port != prefs.getPort();
        boolean mdnsChanged = !prefix.equals(prefs.getMdnsPrefix())
                || chkMdns.isChecked() != prefs.isMdnsEnabled();
        boolean accountChanged = !username.equals(prefs.getUsername()) || !password.isEmpty();
        boolean wasRunning = ServerService.isRunning();

        if (accountChanged) {
            new WebAuth(prefs).updateAccount(username, password);
        }
        prefs.setPort(port);
        prefs.setMdnsPrefix(prefix);
        prefs.setMdnsEnabled(chkMdns.isChecked());

        Toast.makeText(this, R.string.server_saved, Toast.LENGTH_SHORT).show();

        if (wasRunning && (portChanged || mdnsChanged)) {
            stopService(new Intent(this, ServerService.class));
            // Give the old service a moment to release the listening socket, otherwise the
            // new instance fails with "address already in use".
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    startService(new Intent(ServerActivity.this, ServerService.class));
                    lastSecond = 0;
                    lastU = 0;
                    lastD = 0;
                    downBegin = TrafficStats.getUidRxBytes(getApplicationInfo().uid);
                    upBegin = TrafficStats.getUidTxBytes(getApplicationInfo().uid);
                    updateAddress();
                }
            }, 800);
        }
        updateAddress();
        return true;
    }

    private boolean isDefaultPassword(ServerPrefs prefs) {
        return ServerPrefs.DEFAULT_USER.equals(prefs.getUsername())
                && WebAuth.hashPassword(ServerPrefs.DEFAULT_PASSWORD, prefs.getPasswordSalt())
                .equals(prefs.getPasswordHash());
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateAddress();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(timer);
        super.onDestroy();
    }
}
