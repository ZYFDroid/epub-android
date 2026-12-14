package com.zyfdroid.epub.server;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.TrafficStats;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.Formatter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ToggleButton;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.zyfdroid.epub.R;
import com.zyfdroid.epub.utils.SpUtils;

/**
 * Third page: start/stop the embedded web server.
 *
 * <p>It keeps the backup-ftp-server look (round toggle, traffic rings, address card) and the
 * previous behaviour.  In e-ink mode the rings and the 60 fps traffic animation are frozen;
 * only the statistics text refreshes once a second.
 */
public class ServerFragment extends Fragment {

    private ToggleButton btnToggle;
    private TextView txtIps;
    private TextView txtStatistic;
    private View curOuter;
    private View curInner;
    private View cardAddress;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private long downBegin = 0;
    private long upBegin = 0;
    private float animation = 0f;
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
    private String lastMdnsUrl;

    private boolean einkMode;
    private boolean timerRunning = false;

    private final Runnable timer = new Runnable() {
        @Override
        public void run() {
            // Stop as soon as the page becomes hidden; onHiddenChanged starts us again.
            timerRunning = false;
            if (!isAdded() || isHidden() || getView() == null) {
                return;
            }
            final Context ctx = getContext();
            if (ctx == null) {
                return;
            }
            timerRunning = true;

            if (isStarted()) {
                refreshMdnsAddress();

                long down = TrafficStats.getUidRxBytes(ctx.getApplicationInfo().uid) - downBegin;
                long up = TrafficStats.getUidTxBytes(ctx.getApplicationInfo().uid) - upBegin;
                if (down < 0) {
                    down = 0;
                }
                if (up < 0) {
                    up = 0;
                }

                long nowSecond = System.currentTimeMillis() / 1000;
                if (lastSecond != nowSecond) {
                    lastSecond = nowSecond;
                    txtStatistic.setText("↓ " + Formatter.formatFileSize(ctx, down - lastD)
                            + "/s  ↑ " + Formatter.formatFileSize(ctx, up - lastU) + "/s");
                    lastU = up;
                    lastD = down;
                }

                if (einkMode) {
                    // Pure black/white screen: no 60 fps ring animation, no scaling.
                    animation = 1f;
                    rotateD = 0f;
                    rotateU = 0f;
                    curInner.setScaleX(1f);
                    curInner.setScaleY(1f);
                    curOuter.setScaleX(1f);
                    curOuter.setScaleY(1f);
                    curInner.setRotation(0f);
                    curOuter.setRotation(0f);
                    txtIps.setElevation(0);
                    cardAddress.setElevation(0);
                    txtStatistic.setKeepScreenOn(true);
                    handler.postDelayed(timer, 1000);
                    return;
                }

                if (animation < 1) {
                    animation += (1 - animation) * 0.1f;
                    if (animation > 1) {
                        animation = 1;
                    }
                }

                double d = down / 1048576d * 360 - lsd;
                double u = -up / 1048576d * 360 - lsu;
                lsd = down / 1048576d * 360;
                lsu = -up / 1048576d * 360;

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

                curInner.setScaleX(animation);
                curInner.setScaleY(animation);
                curOuter.setScaleX(animation);
                curOuter.setScaleY(animation);
                txtIps.setElevation(5 * getResources().getDisplayMetrics().density * animation);
                handler.postDelayed(timer, 16);
            } else {
                // The server is gone: drop the mDNS line as well.
                if (lastMdnsUrl != null) {
                    lastMdnsUrl = null;
                    updateAddress();
                }

                if (einkMode) {
                    animation = 0f;
                    curInner.setScaleX(0f);
                    curInner.setScaleY(0f);
                    curOuter.setScaleX(0f);
                    curOuter.setScaleY(0f);
                    curInner.setRotation(0f);
                    curOuter.setRotation(0f);
                    txtStatistic.setText("");
                    txtStatistic.setKeepScreenOn(false);
                    txtIps.setElevation(0);
                    cardAddress.setElevation(0);
                    handler.postDelayed(timer, 1000);
                    return;
                }

                if (animation > 0) {
                    animation -= animation * 0.1f;
                    if (animation < 0) {
                        animation = 0;
                    }
                }
                txtStatistic.setText("");
                txtIps.setElevation(0);
                curInner.setScaleX(animation);
                curInner.setScaleY(animation);
                curOuter.setScaleX(animation);
                curOuter.setScaleY(animation);
                txtIps.setElevation(5 * getResources().getDisplayMetrics().density * animation);
                handler.postDelayed(timer, 16);
            }
        }
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_server, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        final Context context = requireContext();
        einkMode = SpUtils.getInstance(context).getEinkMode();

        ServerPrefs prefs = new ServerPrefs(context);
        prefs.ensureInitialized();

        curInner = view.findViewById(R.id.cirInner);
        curOuter = view.findViewById(R.id.cirOuter);
        txtIps = view.findViewById(R.id.txtIps);
        txtStatistic = view.findViewById(R.id.txtStatistic);
        cardAddress = view.findViewById(R.id.cardAddress);
        btnToggle = view.findViewById(R.id.btnToggle);

        boolean running = ServerService.isRunning();
        btnToggle.setChecked(running);
        animation = running ? 1f : 0f;
        curInner.setScaleX(animation);
        curInner.setScaleY(animation);
        curOuter.setScaleX(animation);
        curOuter.setScaleY(animation);
        txtStatistic.setKeepScreenOn(running);
        if (einkMode) {
            curInner.setRotation(0);
            curOuter.setRotation(0);
            txtIps.setElevation(0);
            cardAddress.setElevation(0);
        }
        if (running) {
            downBegin = TrafficStats.getUidRxBytes(context.getApplicationInfo().uid);
            upBegin = TrafficStats.getUidTxBytes(context.getApplicationInfo().uid);
        }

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
    }

    @Override
    public void onResume() {
        super.onResume();
        if (!isHidden()) {
            startTimer();
            updateAddress();
        }
    }

    @Override
    public void onPause() {
        stopTimer();
        super.onPause();
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (hidden) {
            stopTimer();
        } else {
            startTimer();
            updateAddress();
        }
    }

    private void startTimer() {
        if (timerRunning || !isAdded() || isHidden() || getView() == null) {
            return;
        }
        timerRunning = true;
        handler.postDelayed(timer, 500);
    }

    private void stopTimer() {
        handler.removeCallbacks(timer);
        timerRunning = false;
    }

    @Override
    public void onDestroyView() {
        stopTimer();
        handler.removeCallbacksAndMessages(null);
        super.onDestroyView();
    }

    private boolean isStarted() {
        return ServerService.isRunning();
    }

    private void startServer() {
        if (isStarted()) {
            return;
        }
        final Context context = requireContext();
        context.startService(new Intent(context, ServerService.class));
        downBegin = TrafficStats.getUidRxBytes(context.getApplicationInfo().uid);
        upBegin = TrafficStats.getUidTxBytes(context.getApplicationInfo().uid);
        lastD = 0;
        lastU = 0;
        lastSecond = 0;
        dvd = 30;
        dvu = -30;
        rotateD = -90f;
        rotateU = 90f;
        // The service stops itself when the socket cannot be bound; tell the user instead of
        // leaving the toggle checked forever.
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!isAdded() || getView() == null) {
                    return;
                }
                if (!isStarted() && btnToggle.isChecked()) {
                    btnToggle.setChecked(false);
                    Toast.makeText(requireContext(),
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
            requireContext().stopService(new Intent(requireContext(), ServerService.class));
        }
    }

    public void openInBrowser() {
        if (!isStarted()) {
            Toast.makeText(requireContext(), R.string.server_stopped, Toast.LENGTH_SHORT).show();
            return;
        }
        int port = new ServerPrefs(requireContext()).getPort();
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("http://127.0.0.1:" + port + "/")));
        } catch (Exception e) {
            Toast.makeText(requireContext(), R.string.server_open_web, Toast.LENGTH_SHORT).show();
        }
    }

    /** Repaints the address block and the mDNS status line. */
    private void updateAddress() {
        if (getContext() == null || txtIps == null) {
            return;
        }
        ServerPrefs prefs = new ServerPrefs(requireContext());
        boolean running = isStarted();
        if (running) {
            StringBuilder text = new StringBuilder(
                    ServerService.buildAddressText(requireContext(), prefs.getPort()));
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

    public void showSettingsDialog() {
        final Context context = requireContext();
        final ServerPrefs prefs = new ServerPrefs(context);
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

        final androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.server_settings)
                .setView(content)
                .setPositiveButton(android.R.string.ok, null)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.show();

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
            Toast.makeText(requireContext(), R.string.server_invalid_port, Toast.LENGTH_SHORT).show();
            return false;
        }
        if (port < ServerPrefs.MIN_PORT || port > ServerPrefs.MAX_PORT) {
            Toast.makeText(requireContext(), R.string.server_invalid_port, Toast.LENGTH_SHORT).show();
            return false;
        }
        String username = txtUser.getText().toString().trim();
        if (username.isEmpty()) {
            Toast.makeText(requireContext(), R.string.server_invalid_username, Toast.LENGTH_SHORT).show();
            return false;
        }
        String prefix = txtMdnsPrefix.getText().toString().trim();
        String prefixError = ServerPrefs.validatePrefix(prefix);
        if (prefixError != null) {
            Toast.makeText(requireContext(), prefixError, Toast.LENGTH_SHORT).show();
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

        Toast.makeText(requireContext(), R.string.server_saved, Toast.LENGTH_SHORT).show();

        if (wasRunning && (portChanged || mdnsChanged)) {
            final Context appContext = requireContext().getApplicationContext();
            appContext.stopService(new Intent(appContext, ServerService.class));
            // Give the old service a moment to release the listening socket, otherwise the
            // new instance fails with "address already in use".
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    appContext.startService(new Intent(appContext, ServerService.class));
                    lastSecond = 0;
                    lastU = 0;
                    lastD = 0;
                    downBegin = TrafficStats.getUidRxBytes(appContext.getApplicationInfo().uid);
                    upBegin = TrafficStats.getUidTxBytes(appContext.getApplicationInfo().uid);
                    if (isAdded()) {
                        updateAddress();
                    }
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
}
