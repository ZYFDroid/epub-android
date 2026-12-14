package com.zyfdroid.epub.server;

import android.util.Base64;
import android.util.Log;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Password verification and cookie based login tokens for the single web account.
 *
 * <p>A token is a random 256 bit value stored in {@link ServerPrefs} together with the user and the
 * expiry time, so it survives an app restart ("remember me") but can be revoked server side when
 * the account is changed. Changing the account invalidates every token.
 */
public final class WebAuth {

    private static final String TAG = "WebAuth";

    public static final String COOKIE_NAME = "epubium_token";

    private static final int PBKDF2_ITERATIONS = 12000;
    private static final int KEY_BITS = 256;
    private static final long TOKEN_TTL_MS = 365L * 24 * 3600 * 1000;
    private static final long DAY_MS = 24L * 3600 * 1000;

    private static final int MAX_FAILURES = 5;
    private static final long FAILURE_WINDOW_MS = 10L * 60 * 1000;

    private static final char[] HEX = "0123456789abcdef".toCharArray();

    /** Token storage is shared by the server and the settings screen. */
    private static final Object TOKEN_LOCK = new Object();

    private final ServerPrefs prefs;
    private final SecureRandom random = new SecureRandom();

    private int failures = 0;
    private long failureWindowStart = 0;

    public WebAuth(ServerPrefs prefs) {
        this.prefs = prefs;
    }

    // ------------------------------------------------------------------ password hashing

    public static String newSalt() {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        return Base64.encodeToString(salt, Base64.NO_WRAP);
    }

    public static String hashPassword(String password, String saltBase64) {
        try {
            byte[] salt = Base64.decode(saltBase64, Base64.NO_WRAP);
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BITS);
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1");
            byte[] hash = factory.generateSecret(spec).getEncoded();
            spec.clearPassword();
            return Base64.encodeToString(hash, Base64.NO_WRAP);
        } catch (Exception e) {
            Log.e(TAG, "Cannot hash password", e);
            return "";
        }
    }

    public boolean verifyCredentials(String username, String password) {
        if (username == null || password == null) {
            return false;
        }
        String salt = prefs.getPasswordSalt();
        String actual = hashPassword(password, salt);
        boolean userOk = prefs.getUsername().equals(username.trim());
        boolean passwordOk = constantTimeEquals(prefs.getPasswordHash(), actual);
        return userOk && passwordOk;
    }

    /** Replaces the account. A blank password keeps the current one. All tokens are invalidated. */
    public void updateAccount(String username, String newPassword) {
        synchronized (TOKEN_LOCK) {
            if (newPassword == null || newPassword.isEmpty()) {
                prefs.setCredentials(username, prefs.getPasswordHash(), prefs.getPasswordSalt());
            } else {
                String salt = newSalt();
                prefs.setCredentials(username, hashPassword(newPassword, salt), salt);
            }
            prefs.saveTokens(new HashMap<String, ServerPrefs.TokenRecord>());
        }
    }

    // ------------------------------------------------------------------ login throttling

    public synchronized boolean isThrottled() {
        if (failures < MAX_FAILURES) {
            return false;
        }
        if (System.currentTimeMillis() - failureWindowStart > FAILURE_WINDOW_MS) {
            failures = 0;
            return false;
        }
        return true;
    }

    public synchronized void recordFailure() {
        long now = System.currentTimeMillis();
        if (failures == 0 || now - failureWindowStart > FAILURE_WINDOW_MS) {
            failures = 1;
            failureWindowStart = now;
        } else {
            failures++;
        }
    }

    public synchronized void recordSuccess() {
        failures = 0;
    }

    // ------------------------------------------------------------------ tokens

    public String issueToken(String username, String userAgent, String ip) {
        byte[] raw = new byte[32];
        random.nextBytes(raw);
        String token = toHex(raw);
        long now = System.currentTimeMillis();
        synchronized (TOKEN_LOCK) {
            Map<String, ServerPrefs.TokenRecord> tokens = prefs.getTokens();
            purgeExpired(tokens, now);
            tokens.put(token, new ServerPrefs.TokenRecord(
                    username, userAgent, ip, now, now + TOKEN_TTL_MS));
            prefs.saveTokens(tokens);
        }
        return token;
    }

    /** @return the token record with a renewed expiry, or {@code null} when it is not valid. */
    public ServerPrefs.TokenRecord validate(String token) {
        if (token == null || token.isEmpty()) {
            return null;
        }
        long now = System.currentTimeMillis();
        synchronized (TOKEN_LOCK) {
            Map<String, ServerPrefs.TokenRecord> tokens = prefs.getTokens();
            ServerPrefs.TokenRecord record = tokens.get(token);
            if (record == null) {
                return null;
            }
            if (record.expires <= now) {
                tokens.remove(token);
                prefs.saveTokens(tokens);
                return null;
            }
            // Sliding renewal, persisted at most once a day to keep the flash writes low.
            if (record.expires - now <= TOKEN_TTL_MS - DAY_MS) {
                record.expires = now + TOKEN_TTL_MS;
                prefs.saveTokens(tokens);
            }
            return record;
        }
    }

    public void revoke(String token) {
        if (token == null || token.isEmpty()) {
            return;
        }
        synchronized (TOKEN_LOCK) {
            Map<String, ServerPrefs.TokenRecord> tokens = prefs.getTokens();
            if (tokens.remove(token) != null) {
                prefs.saveTokens(tokens);
            }
        }
    }

    public void revokeAll() {
        synchronized (TOKEN_LOCK) {
            prefs.saveTokens(new HashMap<String, ServerPrefs.TokenRecord>());
        }
    }

    private static void purgeExpired(Map<String, ServerPrefs.TokenRecord> tokens, long now) {
        Iterator<Map.Entry<String, ServerPrefs.TokenRecord>> iterator = tokens.entrySet().iterator();
        while (iterator.hasNext()) {
            ServerPrefs.TokenRecord record = iterator.next().getValue();
            if (record == null || record.expires <= now) {
                iterator.remove();
            }
        }
    }

    // ------------------------------------------------------------------ cookie helpers

    /** Reads our cookie value out of a raw {@code Cookie} request header. */
    public static String readCookie(String cookieHeader) {
        if (cookieHeader == null) {
            return null;
        }
        for (String part : cookieHeader.split(";")) {
            int equals = part.indexOf('=');
            if (equals <= 0) {
                continue;
            }
            if (part.substring(0, equals).trim().equals(COOKIE_NAME)) {
                return part.substring(equals + 1).trim();
            }
        }
        return null;
    }

    public static String createCookie(String token) {
        return COOKIE_NAME + "=" + token
                + "; Path=/; Max-Age=" + (TOKEN_TTL_MS / 1000)
                + "; HttpOnly; SameSite=Lax";
    }

    public static String clearCookie() {
        return COOKIE_NAME + "=; Path=/; Max-Age=0; HttpOnly; SameSite=Lax";
    }

    // ------------------------------------------------------------------ small utilities

    private static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return MessageDigest.isEqual(a.getBytes(), b.getBytes());
    }

    private static String toHex(byte[] data) {
        char[] out = new char[data.length * 2];
        for (int i = 0; i < data.length; i++) {
            int value = data[i] & 0xff;
            out[i * 2] = HEX[value >>> 4];
            out[i * 2 + 1] = HEX[value & 0x0f];
        }
        return new String(out);
    }
}
