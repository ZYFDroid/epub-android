package com.zyfdroid.epub.server;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.util.Log;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.Locale;

import javax.jmdns.JmDNS;
import javax.jmdns.ServiceInfo;

/**
 * Advertises the web server over mDNS as {@code http://<prefix>-epubium.local:<port>/} and as an
 * {@code _http._tcp} service that Bonjour browsers can list.
 *
 * <p>The device host name is fixed by us (that is why jmDNS is used instead of {@code NsdManager},
 * which only offers a random {@code android_xxxx.local} name). Registration blocks while jmDNS
 * probes the network, so it must be called from a background thread.
 */
public final class MdnsAdvertiser {

    private static final String TAG = "MdnsAdvertiser";

    /** Trailing dot is required by the DNS-SD format. */
    private static final String SERVICE_TYPE = "_http._tcp.local.";
    private static final String LOCAL_SUFFIX = ".local";

    private final Context appContext;
    private final String hostName;
    private final int port;
    private final String serviceName;

    private JmDNS jmDns;
    private ServiceInfo serviceInfo;
    private WifiManager.MulticastLock multicastLock;

    private boolean conflict;
    private String effectiveHost;

    public MdnsAdvertiser(Context context, String hostName, int port, String serviceName) {
        this.appContext = context.getApplicationContext();
        this.hostName = hostName;
        this.port = port;
        this.serviceName = serviceName;
    }

    /** @return {@code null} when registration succeeded, otherwise a user facing error message. */
    public synchronized String register() {
        conflict = false;
        effectiveHost = hostName;
        InetAddress address = findLanIpv4();
        if (address == null) {
            return "找不到局域网 IPv4 地址（请确认已连接 Wi-Fi）";
        }
        acquireMulticastLock();
        try {
            jmDns = JmDNS.create(address, hostName);
            effectiveHost = normalizeHost(jmDns.getHostName());
            if (!hostName.equals(effectiveHost)) {
                conflict = true;
                Log.w(TAG, "host name conflict, requested " + hostName + ", got " + effectiveHost);
            }
            serviceInfo = ServiceInfo.create(SERVICE_TYPE, serviceName, port, "path=/");
            jmDns.registerService(serviceInfo);
            Log.i(TAG, "mDNS registered: " + effectiveHost + LOCAL_SUFFIX + ":" + port);
            return null;
        } catch (IOException e) {
            Log.e(TAG, "mDNS registration failed", e);
            closeQuietly();
            releaseMulticastLock();
            return "mDNS 注册失败：" + e.getMessage();
        } catch (Throwable t) {
            Log.e(TAG, "mDNS registration crashed", t);
            closeQuietly();
            releaseMulticastLock();
            return "mDNS 注册异常：" + t;
        }
    }

    public synchronized void unregister() {
        if (jmDns != null) {
            try {
                if (serviceInfo != null) {
                    jmDns.unregisterService(serviceInfo);
                }
                jmDns.close();
            } catch (Throwable t) {
                Log.w(TAG, "mDNS unregister failed", t);
            }
        }
        jmDns = null;
        serviceInfo = null;
        releaseMulticastLock();
    }

    public synchronized boolean isRegistered() {
        return jmDns != null;
    }

    /** The host name jmDNS actually uses, which differs from the requested one on a name conflict. */
    public synchronized String getEffectiveHost() {
        return effectiveHost == null ? hostName : effectiveHost;
    }

    public synchronized boolean hasConflict() {
        return conflict;
    }

    public synchronized String getDomain() {
        return getEffectiveHost() + LOCAL_SUFFIX;
    }

    // ------------------------------------------------------------------ internals

    private void closeQuietly() {
        try {
            if (jmDns != null) {
                jmDns.close();
            }
        } catch (Throwable ignored) {
            // Nothing left to do.
        }
        jmDns = null;
        serviceInfo = null;
    }

    /**
     * Picks the IPv4 address of the Wi-Fi interface. Passing it explicitly keeps jmDNS from
     * advertising a cellular or USB address, which would not be reachable from the LAN.
     */
    private static InetAddress findLanIpv4() {
        InetAddress best = null;
        InetAddress fallback = null;
        try {
            for (NetworkInterface networkInterface : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!networkInterface.isUp() || networkInterface.isLoopback()) {
                    continue;
                }
                String name = networkInterface.getName() == null ? "" : networkInterface.getName().toLowerCase(Locale.US);
                if (name.startsWith("rndis") || name.startsWith("usb")
                        || name.startsWith("tun") || name.startsWith("p2p")) {
                    continue;
                }
                for (InetAddress address : Collections.list(networkInterface.getInetAddresses())) {
                    if (!(address instanceof Inet4Address) || address.isLoopbackAddress()) {
                        continue;
                    }
                    if (name.equals("wlan0")) {
                        return address;
                    }
                    if (best == null && (name.startsWith("wlan") || name.startsWith("ap")
                            || name.startsWith("eth"))) {
                        best = address;
                    } else if (fallback == null) {
                        fallback = address;
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Cannot enumerate network interfaces", t);
            return null;
        }
        return best != null ? best : fallback;
    }

    private void acquireMulticastLock() {
        try {
            WifiManager wifiManager = (WifiManager) appContext.getSystemService(Context.WIFI_SERVICE);
            if (wifiManager == null) {
                return;
            }
            multicastLock = wifiManager.createMulticastLock("epubium-mdns");
            multicastLock.setReferenceCounted(true);
            multicastLock.acquire();
        } catch (Throwable t) {
            Log.w(TAG, "Cannot acquire multicast lock", t);
            multicastLock = null;
        }
    }

    private void releaseMulticastLock() {
        if (multicastLock != null) {
            try {
                if (multicastLock.isHeld()) {
                    multicastLock.release();
                }
            } catch (Throwable ignored) {
                // Nothing left to do.
            }
            multicastLock = null;
        }
    }

    private static String normalizeHost(String host) {
        if (host == null) {
            return "";
        }
        String value = host.trim().toLowerCase(Locale.US);
        if (value.endsWith(".")) {
            value = value.substring(0, value.length() - 1);
        }
        if (value.endsWith(LOCAL_SUFFIX)) {
            value = value.substring(0, value.length() - LOCAL_SUFFIX.length());
        }
        if (value.endsWith(".")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }
}
