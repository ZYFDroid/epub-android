package com.zyfdroid.epub.server;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;
import android.widget.Toast;

import com.zyfdroid.epub.R;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.Locale;

import fi.iki.elonen.NanoHTTPD;

/**
 * Keeps the web server (and its mDNS advertisement) alive while the app is in the background.
 */
public class ServerService extends Service {

    private static final String TAG = "ServerService";

    private static volatile EPUBiumServer server;
    private static volatile MdnsAdvertiser mdns;
    /** Full {@code http://<host>.local:<port>/} URL once mDNS registration finished, else null. */
    private static volatile String mdnsUrl;
    private static volatile String mdnsError;
    private static volatile String mdnsWarning;

    public static boolean isRunning() {
        return server != null;
    }

    public static EPUBiumServer getServer() {
        return server;
    }

    public static MdnsAdvertiser getMdns() {
        return mdns;
    }

    public static String getMdnsUrl() {
        return mdnsUrl;
    }

    public static String getMdnsError() {
        return mdnsError;
    }

    public static String getMdnsWarning() {
        return mdnsWarning;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        ServerPrefs prefs = new ServerPrefs(this);
        prefs.ensureInitialized();
        stopInternal();

        try {
            EPUBiumServer created = new EPUBiumServer(this);
            created.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false);
            server = created;
        } catch (Exception e) {
            Log.e(TAG, "Cannot start web server", e);
            Toast.makeText(this, getString(R.string.server_start_failed, e.getMessage()),
                    Toast.LENGTH_LONG).show();
            stopSelf();
            return START_NOT_STICKY;
        }

        String title = getString(R.string.server_running);
        String text = buildAddressText(this, prefs.getPort());
        android.app.Notification notification = NotificationUtils.build(this, title, text);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Android 14+ requires the foreground service type declared in the manifest and
            // passed here.  connectedDevice fits a server that only serves devices on the local
            // network and, unlike dataSync, has no six-hour timeout on Android 15.
            startForeground(NotificationUtils.NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } else {
            startForeground(NotificationUtils.NOTIFICATION_ID, notification);
        }
        startMdns();
        return START_NOT_STICKY;
    }

    private void startMdns() {
        if (!new ServerPrefs(this).isMdnsEnabled()) {
            mdnsError = null;
            mdnsWarning = null;
            return;
        }
        final Context appContext = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                ServerPrefs prefs = new ServerPrefs(appContext);
                MdnsAdvertiser advertiser = new MdnsAdvertiser(
                        appContext,
                        prefs.getMdnsHost(),
                        prefs.getPort(),
                        serviceName());
                String error = advertiser.register();
                if (!isRunning()) {
                    advertiser.unregister();
                    return;
                }
                mdns = advertiser;
                if (error == null && advertiser.isRegistered()) {
                    mdnsUrl = "http://" + advertiser.getDomain() + ":" + prefs.getPort() + "/";
                }
                mdnsError = error;
                mdnsWarning = advertiser.hasConflict()
                        ? "主机名 " + prefs.getMdnsHost() + " 已被占用，实际使用 "
                        + advertiser.getEffectiveHost()
                        : null;
                NotificationUtils.show(appContext, appContext.getString(R.string.server_running),
                        buildAddressText(appContext, new ServerPrefs(appContext).getPort()));
            }
        }, "epubium-mdns").start();
    }

    @Override
    public void onDestroy() {
        stopInternal();
        super.onDestroy();
    }

    private void stopInternal() {
        MdnsAdvertiser advertiser = mdns;
        mdns = null;
        mdnsUrl = null;
        mdnsError = null;
        mdnsWarning = null;
        if (advertiser != null) {
            try {
                advertiser.unregister();
            } catch (Throwable t) {
                Log.w(TAG, "Cannot stop mDNS", t);
            }
        }
        EPUBiumServer current = server;
        server = null;
        if (current != null) {
            try {
                current.stop();
            } catch (Throwable t) {
                Log.w(TAG, "Cannot stop server", t);
            }
        }
        stopForeground(true);
        NotificationUtils.cancel(this);
    }

    /** All URLs the server can be reached at, one per line. */
    public static String buildAddressText(Context ctx, int port) {
        StringBuilder builder = new StringBuilder();
        String mdns = mdnsUrl;
        if (mdns != null) {
            builder.append(mdns).append('\n');
        }
        try {
            for (NetworkInterface networkInterface : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!networkInterface.isUp() || networkInterface.isLoopback()) {
                    continue;
                }
                String name = networkInterface.getName() == null
                        ? "" : networkInterface.getName().toLowerCase(Locale.US);
                if (name.startsWith("rndis") || name.startsWith("usb")
                        || name.startsWith("tun") || name.startsWith("p2p")) {
                    continue;
                }
                for (InetAddress address : Collections.list(networkInterface.getInetAddresses())) {
                    if (address.isLoopbackAddress() || address.getHostAddress().contains(":")) {
                        continue;
                    }
                    builder.append("http://").append(address.getHostAddress())
                            .append(':').append(port).append("/\n");
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Cannot enumerate addresses", e);
        }
        if (builder.length() == 0) {
            return ctx.getString(R.string.no_internet);
        }
        return builder.toString().trim();
    }

    /** Bonjour instance name; DNS-SD limits a label to 63 bytes, so keep it short. */
    private static String serviceName() {
        String name = ("EPUBium-" + EPUBiumServer.deviceName()).replace(' ', '-');
        if (name.length() > 40) {
            name = name.substring(0, 40);
        }
        return name;
    }
}
