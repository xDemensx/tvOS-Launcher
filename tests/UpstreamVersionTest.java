package com.techgenius.tvoslauncher;

/** Host-side regression checks: fork numbering must never hide an upstream update. */
public final class UpstreamVersionTest {
    private static int checks;
    private static void expect(boolean condition, String reason) {
        checks++;
        if (!condition) throw new AssertionError(reason);
    }
    public static void main(String[] args) {
        expect(UpstreamVersion.BASE_VERSION.equals("2.3.0"), "Documented integrated upstream base");
        expect(!UpstreamVersion.isNewer("2.3.0", "v2.3.0"), "Current upstream release");
        expect(UpstreamVersion.isNewer("2.3.0", "2.3.1"), "Patch release is visible despite fork 2.3.0.3");
        expect(UpstreamVersion.isNewer("2.3.0", "2.4.0"), "Minor upstream release");
        expect(UpstreamVersion.isNewer("2.3.0", "3.0.0"), "Major upstream release");
        expect(!UpstreamVersion.isNewer("2.4.0", "2.3.1"), "Already integrated upstream release");
        expect(!UpstreamVersion.isNewer("2.3", "2.3.0"), "Trailing zeros compare equally");
        expect(UpstreamVersion.isNewer("2.9.9", "2.10.0"), "Numeric rather than lexical comparison");
        expect(UpstreamVersion.clean("  v2.4.0 ").equals("2.4.0"), "Tag normalization");
        for (String invalid : new String[]{"", "beta", "2.4.0-rc1", "release-2.4", "2..4"}) {
            expect(!UpstreamVersion.isNewer("2.3.0", invalid), "Invalid or prerelease version: " + invalid);
        }
        expect(!UpstreamVersion.isNewer("2.3.0", null), "Missing tag cannot trigger a notification");
        expect(UpstreamVersion.shouldNotify("2.4.0", ""), "Notify about a new upstream version");
        expect(!UpstreamVersion.shouldNotify("2.4.0", "v2.4.0"), "Notify once per release");
        expect(!UpstreamVersion.shouldNotify("2.3.0", ""), "No notification for the base version");
        expect(UpstreamVersion.shouldNotify("2.5.0", "2.4.0"), "Notify about the next release");
        long start = 10_000_000L;
        expect(UpstreamVersion.shouldCheck(start, 0, false), "Initial check");
        expect(!UpstreamVersion.shouldCheck(start + 1000, start, false), "No check on every Home press");
        expect(UpstreamVersion.shouldCheck(start + UpstreamVersion.DAILY_INTERVAL_MS, start, false), "Daily refresh");
        expect(!UpstreamVersion.shouldCheck(start + 1000, start, true), "Throttle network failures");
        expect(UpstreamVersion.shouldCheck(start + UpstreamVersion.ERROR_INTERVAL_MS, start, true), "Retry a failed check");
        expect(UpstreamVersion.shouldCheck(start - 1, start, false), "Recover after clock rollback");
        System.out.println("Passed " + checks + " upstream version and notification checks");
    }
}
