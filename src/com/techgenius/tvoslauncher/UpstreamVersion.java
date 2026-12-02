package com.techgenius.tvoslauncher;

import java.math.BigInteger;

/** Tracks the upstream base separately from this fork's independently increasing version. */
final class UpstreamVersion {
    // Update only after the author's release has actually been integrated and tested.
    static final String BASE_VERSION = "2.3.0";
    static final long DAILY_INTERVAL_MS = 24 * 60 * 60 * 1000L;
    static final long ERROR_INTERVAL_MS = 60 * 60 * 1000L;

    private UpstreamVersion() { }

    static String clean(String version) {
        if (version == null) return "";
        String value = version.trim().replaceFirst("^[vV]", "");
        return value.matches("[0-9]+(?:\\.[0-9]+)*") ? value : "";
    }

    static boolean isNewer(String base, String latest) {
        String b = clean(base), l = clean(latest);
        if (b.isEmpty() || l.isEmpty()) return false;
        String[] bs = b.split("\\."), ls = l.split("\\.");
        for (int i = 0; i < Math.max(bs.length, ls.length); i++) {
            BigInteger bv = i < bs.length ? new BigInteger(bs[i]) : BigInteger.ZERO;
            BigInteger lv = i < ls.length ? new BigInteger(ls[i]) : BigInteger.ZERO;
            int comparison = lv.compareTo(bv);
            if (comparison != 0) return comparison > 0;
        }
        return false;
    }

    static boolean shouldNotify(String latest, String notified) {
        return isNewer(BASE_VERSION, latest) && !clean(latest).equals(clean(notified));
    }

    static boolean shouldCheck(long now, long lastAttempt, boolean failed) {
        return lastAttempt <= 0 || now < lastAttempt
                || now - lastAttempt >= (failed ? ERROR_INTERVAL_MS : DAILY_INTERVAL_MS);
    }
}
