package org.tvbox.smarttubeproxy;

final class ProxyCandidate {
    final Gateway.Upstream upstream;
    ProxyChecker.Result result;
    long checkedAt, retryAfter;
    int failures, successes, attempts;

    ProxyCandidate(Gateway.Upstream upstream) {
        this.upstream = upstream;
    }

    boolean usable(long now, long freshness) {
        return result != null && result.usable() && now - checkedAt < freshness && retryAfter <= now;
    }

    void record(ProxyChecker.Result observed, long now, boolean active) {
        if (!observed.conclusive) return;
        attempts++;
        if (observed.usable()) {
            successes++;
            failures = 0;
            retryAfter = 0;
        } else if (++failures >= 2) {
            retryAfter = now + 300000;
        }
        if (!active || observed.usable() || failures >= 2) {
            result = observed;
            checkedAt = now;
        }
    }

    double score(int targetSpeed, int targetLatency, int socksPriority) {
        return Math.min(targetSpeed, result.mbps) - result.ms / (double) targetLatency
            + 5.0 * successes / Math.max(1, attempts) - failures * 5
            + (result.status.equals("STABLE") ? 5 : 0)
            + (upstream.protocol.equals("socks5") ? socksPriority : 0);
    }
}
