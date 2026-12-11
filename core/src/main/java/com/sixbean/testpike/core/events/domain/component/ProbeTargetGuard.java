package com.sixbean.testpike.core.events.domain.component;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

/**
 * Refuses probe targets that are cloud instance-metadata endpoints or
 * link-local addresses.
 *
 * <p>The probe doors intentionally reach operator-supplied hosts - a test
 * platform must be able to talk to internal staging systems - so private
 * ranges stay allowed. What is never legitimate is the instance-metadata
 * service: that endpoint hands out cloud credentials to anything that can send
 * it a plain GET, and no test target ever lives there. The deny list is fixed
 * on purpose; an operator override would re-open the hole it closes.
 */
public final class ProbeTargetGuard {

    /** Metadata hostnames and addresses published by the major clouds. */
    private static final Set<String> DENIED_HOSTS = Set.of(
            "169.254.169.254",
            "fd00:ec2::254",
            "metadata.google.internal",
            "metadata.goog");

    private ProbeTargetGuard() {
    }

    /**
     * Returns the human refusal reason for a probe target, or null when the
     * target is allowed.
     */
    public static String refusalFor(URI uri) {
        if (uri == null) {
            return "探测目标地址为空";
        }
        String scheme = uri.getScheme();
        if (scheme == null
                || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
            return "探测目标只支持 http/https 地址";
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            return "探测目标缺少主机名";
        }
        String lower = host.toLowerCase(Locale.ROOT);
        if (DENIED_HOSTS.contains(lower)) {
            return "探测目标指向云实例元数据端点，已拒绝";
        }
        if (isLinkLocalLiteral(lower)) {
            return "探测目标指向链路本地地址，已拒绝";
        }
        return null;
    }

    /** Link-local IPv4 (169.254.0.0/16) and IPv6 (fe80::/10) literals. */
    private static boolean isLinkLocalLiteral(String host) {
        if (host.startsWith("169.254.")) {
            return true;
        }
        if (host.startsWith("fe80:")) {
            return true;
        }
        return host.equals("[fe80::1]") || host.startsWith("[fe80:");
    }
}
