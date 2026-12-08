package x.y.z;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Base64;

import java.security.SecureRandom;
import java.security.spec.KeySpec;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * The password that guards switching Home back to the stock Amazon launcher.
 * Stored as a salted PBKDF2 hash in this app's private preferences. After
 * MAX_TRIES wrong answers in a row, further tries are refused for LOCKOUT_MS.
 */
final class Lock {
    static final int MIN_LENGTH = 4;
    private static final int MAX_TRIES = 5;
    private static final long LOCKOUT_MS = 60 * 1000;
    private static final int ITERATIONS = 10000;

    private static final String PREFS = "lock";

    /** Wrong tries and when the lockout ends; kept in memory only. */
    private static int failures = 0;
    private static long lockedUntil = 0L;

    private Lock() { }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean isSet(Context c) {
        return prefs(c).contains("hash");
    }

    /** Seconds left in the lockout, or 0 if a try is allowed now. */
    static long lockedSeconds() {
        long left = lockedUntil - SystemClock.elapsedRealtime();
        return left > 0 ? (left + 999) / 1000 : 0;
    }

    static void set(Context c, String password) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        prefs(c).edit()
                .putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                .putString("hash", hash(password, salt))
                .apply();
    }

    /** True if `password` is right. Wrong answers count towards the lockout. */
    static boolean check(Context c, String password) {
        if (lockedSeconds() > 0 || !isSet(c)) return false;
        byte[] salt = Base64.decode(prefs(c).getString("salt", ""), Base64.NO_WRAP);
        boolean ok = constantTimeEquals(hash(password, salt), prefs(c).getString("hash", ""));
        if (ok) {
            failures = 0;
        } else if (++failures >= MAX_TRIES) {
            failures = 0;
            lockedUntil = SystemClock.elapsedRealtime() + LOCKOUT_MS;
        }
        return ok;
    }

    private static String hash(String password, byte[] salt) {
        try {
            KeySpec spec = new PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256);
            byte[] h = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).getEncoded();
            return Base64.encodeToString(h, Base64.NO_WRAP);
        } catch (Exception e) {
            throw new IllegalStateException("PBKDF2 unavailable", e);
        }
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a.length() != b.length()) return false;
        int r = 0;
        for (int i = 0; i < a.length(); i++) r |= a.charAt(i) ^ b.charAt(i);
        return r == 0;
    }
}
