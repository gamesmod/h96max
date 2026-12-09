package org.tvbox.panadonikproxy;

import java.util.Arrays;

/** Small, source-documented ByeDPI profiles; each is tested against real media before use. */
final class DpiProfiles {
    static final int COUNT = 2;
    private static final String[][] ARGUMENTS = {
            {"--hosts", ":googlevideo.com", "--disorder", "1", "--auto=torst", "--tlsrec", "1+s"},
            {"--hosts", ":googlevideo.com", "--fake", "-1", "--ttl", "8"}
    };

    private DpiProfiles() { }

    static String[] arguments(int index) {
        if (index < 0 || index >= COUNT) throw new IllegalArgumentException("Unknown DPI profile");
        return Arrays.copyOf(ARGUMENTS[index], ARGUMENTS[index].length);
    }

    static String name(int index) {
        switch (index) {
            case 0: return "disorder/tlsrec";
            case 1: return "fake/ttl";
            default: throw new IllegalArgumentException("Unknown DPI profile");
        }
    }
}
