package com.zyfdroid.epub.server;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;

/**
 * Persistent settings of the embedded web server: listening port, the single account, the mDNS
 * prefix and the login tokens that make a browser "remember" the login.
 */
public final class ServerPrefs {

    public static final int DEFAULT_PORT = 4280;
    public static final int MIN_PORT = 1024;
    public static final int MAX_PORT = 65535;

    public static final String DEFAULT_USER = "admin";
    public static final String DEFAULT_PASSWORD = "123456";

    private static final String PREF_NAME = "epubium_server";
    private static final String KEY_INITIALIZED = "initialized";
    private static final String KEY_PORT = "port";
    private static final String KEY_USERNAME = "username";
    private static final String KEY_PASSWORD_HASH = "passwordHash";
    private static final String KEY_PASSWORD_SALT = "passwordSalt";
    private static final String KEY_MDNS_PREFIX = "mdnsPrefix";
    private static final String KEY_MDNS_ENABLED = "mdnsEnabled";
    private static final String KEY_TOKENS = "tokens";

    private static final String HOST_SUFFIX = "-epubium";
    private static final String DOMAIN_SUFFIX = ".local";
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private final SharedPreferences sp;
    private final Gson gson = new Gson();

    public ServerPrefs(Context ctx) {
        sp = ctx.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------------ one time initialisation

    /**
     * Makes sure the server always has usable credentials. The very first account is
     * {@code admin / 123456}; the user is expected to change it in the server screen.
     */
    public void ensureInitialized() {
        if (sp.getBoolean(KEY_INITIALIZED, false)) {
            return;
        }
        String salt = WebAuth.newSalt();
        String hash = WebAuth.hashPassword(DEFAULT_PASSWORD, salt);
        sp.edit()
                .putBoolean(KEY_INITIALIZED, true)
                .putString(KEY_USERNAME, DEFAULT_USER)
                .putString(KEY_PASSWORD_HASH, hash)
                .putString(KEY_PASSWORD_SALT, salt)
                .putString(KEY_MDNS_PREFIX, randomPrefix())
                .putInt(KEY_PORT, DEFAULT_PORT)
                .apply();
    }

    // ------------------------------------------------------------------ port

    public int getPort() {
        int port = sp.getInt(KEY_PORT, DEFAULT_PORT);
        if (port < MIN_PORT || port > MAX_PORT) {
            return DEFAULT_PORT;
        }
        return port;
    }

    public void setPort(int port) {
        sp.edit().putInt(KEY_PORT, port).apply();
    }

    // ------------------------------------------------------------------ credentials

    public String getUsername() {
        return sp.getString(KEY_USERNAME, DEFAULT_USER);
    }

    public String getPasswordHash() {
        return sp.getString(KEY_PASSWORD_HASH, "");
    }

    public String getPasswordSalt() {
        return sp.getString(KEY_PASSWORD_SALT, "");
    }

    public void setCredentials(String username, String hash, String salt) {
        sp.edit()
                .putString(KEY_USERNAME, username)
                .putString(KEY_PASSWORD_HASH, hash)
                .putString(KEY_PASSWORD_SALT, salt)
                .apply();
    }

    // ------------------------------------------------------------------ mDNS

    /** Prefix of the advertised host name, e.g. {@code a3f91c} for {@code a3f91c-epubium.local}. */
    public String getMdnsPrefix() {
        String prefix = sp.getString(KEY_MDNS_PREFIX, "");
        if (prefix == null || prefix.isEmpty()) {
            prefix = randomPrefix();
            sp.edit().putString(KEY_MDNS_PREFIX, prefix).apply();
        }
        return prefix;
    }

    public void setMdnsPrefix(String prefix) {
        sp.edit().putString(KEY_MDNS_PREFIX, prefix).apply();
    }

    public boolean isMdnsEnabled() {
        return sp.getBoolean(KEY_MDNS_ENABLED, true);
    }

    public void setMdnsEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_MDNS_ENABLED, enabled).apply();
    }

    /** Host name without the {@code .local} suffix. */
    public String getMdnsHost() {
        return getMdnsPrefix() + HOST_SUFFIX;
    }

    public String getMdnsDomain() {
        return getMdnsHost() + DOMAIN_SUFFIX;
    }

    /** @return {@code null} when the prefix is usable, otherwise the reason why it is not. */
    public static String validatePrefix(String prefix) {
        if (prefix == null || prefix.isEmpty()) {
            return "前缀不能为空";
        }
        if (prefix.length() > 20) {
            return "前缀最长 20 个字符";
        }
        for (int i = 0; i < prefix.length(); i++) {
            char c = prefix.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '-';
            if (!ok) {
                return "前缀只能包含字母、数字和连字符";
            }
        }
        if (prefix.charAt(0) == '-' || prefix.charAt(prefix.length() - 1) == '-') {
            return "前缀不能以连字符开头或结尾";
        }
        return null;
    }

    // ------------------------------------------------------------------ login tokens

    public static final class TokenRecord {
        public String user;
        public String userAgent;
        public String ip;
        public long created;
        public long expires;

        public TokenRecord() {
        }

        public TokenRecord(String user, String userAgent, String ip, long created, long expires) {
            this.user = user;
            this.userAgent = userAgent;
            this.ip = ip;
            this.created = created;
            this.expires = expires;
        }
    }

    public synchronized Map<String, TokenRecord> getTokens() {
        String json = sp.getString(KEY_TOKENS, "");
        if (json == null || json.isEmpty()) {
            return new HashMap<>();
        }
        try {
            Type type = new TypeToken<Map<String, TokenRecord>>() {
            }.getType();
            Map<String, TokenRecord> result = gson.fromJson(json, type);
            return result == null ? new HashMap<String, TokenRecord>() : result;
        } catch (Exception e) {
            return new HashMap<>();
        }
    }

    public synchronized void saveTokens(Map<String, TokenRecord> tokens) {
        sp.edit().putString(KEY_TOKENS, gson.toJson(tokens)).apply();
    }

    // ------------------------------------------------------------------ misc

    private static String randomPrefix() {
        SecureRandom random = new SecureRandom();
        StringBuilder sb = new StringBuilder(6);
        for (int i = 0; i < 6; i++) {
            sb.append(HEX[random.nextInt(HEX.length)]);
        }
        return sb.toString();
    }
}
