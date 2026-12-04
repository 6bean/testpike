package com.sixbean.testpike.core.executor.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;

/**
 * Shared production-host door used by every dispatch family that starts an
 * autonomous crawl (whole-site survey, roam testing). A start URL whose host
 * matches {@code testpike.prod-blacklist} is refused while the family's own
 * allow-prod hot key stays off; the refusal names the matched host, the
 * settings path and the key literal, then suggests the fallback (cause +
 * where to change + what to change).
 * <p>Single source on purpose: before this door each dispatch class carried a
 * copy of the same guard-and-message block, and copy drift silently diverges
 * over time (shared-logic single source).
 */
@Component
public class ProductionDispatchDoor {

    /** State-changing verbs: a production host needs a second, per-request confirmation. */
    private static final Set<String> WRITE_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

    private final ProdBlacklistGuard prodBlacklistGuard;
    private final SystemConfigReader configReader;

    public ProductionDispatchDoor(ProdBlacklistGuard prodBlacklistGuard,
                                  SystemConfigReader configReader) {
        this.prodBlacklistGuard = prodBlacklistGuard;
        this.configReader = configReader;
    }

    /**
     * Refuse a production-host start URL unless the family allow-prod key is on.
     *
     * @param startUrl     the URL about to be crawled
     * @param allowProdKey hot key literal that unlocks production for this family
     * @param wordings     per-family wording slots for the refusal sentence
     */
    public void refuseProductionHost(String startUrl, String allowProdKey,
                                     ProductionRefusalWordings wordings) {
        if (!prodBlacklistGuard.matches(startUrl)
                || configReader.getBoolean(allowProdKey, false)) {
            return;
        }
        String host = ProdBlacklistGuard.hostOf(startUrl);
        throw new ServiceException(String.format(
                "%s未发起：%s %s 的域名 %s 在生产域名名单中，默认不允许对生产环境%s。"
                        + "确认该环境可以%s后，请到「系统设置 → 系统参数」搜索并开启 %s，再重新发起；"
                        + "或改用非生产域名的%s。",
                wordings.featureLabel(), wordings.subjectLabel(), startUrl, host,
                wordings.activityLabel(), wordings.confirmLabel(), allowProdKey,
                wordings.alternativeLabel()), BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("executor.production_host.refused",
                        wordings.featureLabel(), startUrl, host, allowProdKey);
    }

    /**
     * Refuse a state-changing request aimed at a production host unless the
     * family master key is on AND this very request carried its own
     * confirmation. Two locks on purpose: the master key keeps the family off
     * production by default, and the per-request flag keeps a single mis-click
     * from writing to a live page after the key was turned on once.
     * <p>A read (GET) request or a non-production host passes untouched — the
     * policy only covers writes against the production list.
     *
     * @param method             judged request method (blank or GET means a read)
     * @param startUrl           target url about to receive the request
     * @param perRequestConfirmed whether this request carried its own confirmation
     * @param allowProdWriteKey  hot key literal that unlocks production writes for this family
     * @param wordings           per-family wording slots for the refusal sentence
     */
    public void refuseUnconfirmedProductionWrite(String method, String startUrl,
                                                boolean perRequestConfirmed,
                                                String allowProdWriteKey,
                                                ProductionRefusalWordings wordings) {
        String verb = method == null ? "" : method.strip().toUpperCase(Locale.ROOT);
        if (!WRITE_METHODS.contains(verb) || !prodBlacklistGuard.matches(startUrl)) {
            return;
        }
        String host = ProdBlacklistGuard.hostOf(startUrl);
        if (!configReader.getBoolean(allowProdWriteKey, false)) {
            throw new ServiceException(String.format(
                    "%s not started: this request would send %s to %s on production domain %s,"
                            + " and production write requests are blocked by default."
                            + " Confirm the environment accepts writes, turn on %s under"
                            + " System settings, tick the per-request confirmation and submit again;"
                            + " or switch to a non-production %s.",
                    wordings.featureLabel(), verb, startUrl, host, allowProdWriteKey,
                    wordings.alternativeLabel()), BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("executor.production_write.refused",
                            wordings.featureLabel(), verb, startUrl, host, allowProdWriteKey);
        }
        if (!perRequestConfirmed) {
            throw new ServiceException(String.format(
                    "%s not started: %s on %s is unlocked by %s, but this request did not carry"
                            + " its own confirmation. Tick the write confirmation in the survey form"
                            + " and submit again, or switch to a non-production %s.",
                    wordings.featureLabel(), verb, startUrl, host, allowProdWriteKey,
                    wordings.alternativeLabel()), BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("executor.production_write.unconfirmed",
                            wordings.featureLabel(), verb, startUrl, host, allowProdWriteKey);
        }
    }

    /** True when the verb changes state on the target page. */
    public static boolean isWriteMethod(String method) {
        return method != null && WRITE_METHODS.contains(method.strip().toUpperCase(Locale.ROOT));
    }
}
