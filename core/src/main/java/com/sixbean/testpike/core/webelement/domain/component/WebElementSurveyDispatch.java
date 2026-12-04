package com.sixbean.testpike.core.webelement.domain.component;

import com.sixbean.testpike.core.executor.domain.component.ProductionDispatchDoor;
import com.sixbean.testpike.core.executor.domain.component.ProductionRefusalWordings;
import com.sixbean.testpike.core.explore.api.dto.ExploreCreateInput;
import com.sixbean.testpike.core.explore.domain.service.ExploreService;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Survey task dispatch entry (WE-S4 segment P2b): turns one "survey this page"
 * request into an explore session through the SAME
 * {@link ExploreService#create} chain the explore page dialog uses — no
 * second INSERT path (shared-logic single source). The goal text carries the
 * survey marker shared with {@link WebElementSurveyCollector#isSurveyGoal}
 * plus the declared viewport classes read through
 * {@link SurveyEnvelopeTiers#declared} (single source shared with the
 * envelope attach point); an unset key honestly declares no tiers (default
 * viewport only) instead of guessing. The machine-side tier list reaches the
 * executor on the step envelope (viewportClasses), attached at
 * {@code ExploreServiceImpl.submitAct}. A survey may bind a captured login
 * state by name; the name rides the session row and reaches the executor
 * through the existing SessionStateSupport single source (no second
 * injection implementation here).
 */
@Component
public class WebElementSurveyDispatch {

    /** Install key literal lives on the shared tiers component (R40 single source). */
    static final String VIEWPORT_CLASSES_KEY = SurveyEnvelopeTiers.VIEWPORT_CLASSES_KEY;

    /** Hot key that unlocks write-method surveys against production domains (factory off). */
    public static final String ALLOW_PROD_WRITE_KEY = "element.survey.allow-prod-write";

    /** Per-family wording slots for the shared production guard refusal sentence. */
    public static final ProductionRefusalWordings PRODUCTION_WORDINGS = new ProductionRefusalWordings(
            "Survey this page", "page URL", "run a survey", "run a survey", "page URL");

    private final ExploreService exploreService;
    private final SurveyEnvelopeTiers surveyEnvelopeTiers;
    private final ProductionDispatchDoor productionDispatchDoor;

    public WebElementSurveyDispatch(ExploreService exploreService,
                                    SurveyEnvelopeTiers surveyEnvelopeTiers,
                                    ProductionDispatchDoor productionDispatchDoor) {
        this.exploreService = exploreService;
        this.surveyEnvelopeTiers = surveyEnvelopeTiers;
        this.productionDispatchDoor = productionDispatchDoor;
    }

    /**
     * Create one survey explore session for the given page.
     *
     * @param operatorId acting user id (session audit trail)
     * @param projectId  project whose page ledger receives the survey
     * @param startUrl   page url to survey; validated by the shared create chain
     * @return the new explore session id
     */
    public long dispatch(long operatorId, long projectId, String startUrl) {
        return dispatch(operatorId, projectId, startUrl, null, false);
    }

    /**
     * Create one survey explore session carrying a judged request envelope.
     * <p>The envelope supplies the method, the masked JSON that gets stored on
     * the session row and — when it binds a login state — the state name that
     * reaches the executor through the existing login-state channel
     * ({@code ExploreServiceImpl.attachSessionStateDeclaration}); no second
     * injection implementation is introduced here. A null envelope is the
     * legacy plain-GET survey: the session row records GET with no envelope,
     * exactly how such a request was previously dispatched.
     *
     * @param operatorId acting user id (session audit trail)
     * @param projectId  project whose page ledger receives the survey
     * @param startUrl   page url to survey; validated by the shared create chain
     * @param envelope   judged request envelope, or null for a plain GET survey
     * @return the new explore session id
     */
    public long dispatch(long operatorId, long projectId, String startUrl,
                         SurveyRequestSnapshot envelope) {
        return dispatch(operatorId, projectId, startUrl, envelope, false);
    }

    /**
     * Create one survey explore session carrying a judged request envelope and
     * the per-request production-write confirmation. A state-changing method
     * against a production domain is refused here unless the family master key
     * is on and this request confirmed itself — the shared production door owns
     * that judgment so the later try-it door reads the same policy.
     *
     * @param operatorId          acting user id (session audit trail)
     * @param projectId           project whose page ledger receives the survey
     * @param startUrl            page url to survey; validated by the shared create chain
     * @param envelope            judged request envelope, or null for a plain GET survey
     * @param perRequestConfirmed whether this request confirmed a production write
     * @return the new explore session id
     */
    public long dispatch(long operatorId, long projectId, String startUrl,
                         SurveyRequestSnapshot envelope, boolean perRequestConfirmed) {
        String url = startUrl == null ? "" : startUrl.strip();
        productionDispatchDoor.refuseUnconfirmedProductionWrite(
                envelope == null ? null : envelope.method(), url, perRequestConfirmed,
                ALLOW_PROD_WRITE_KEY, PRODUCTION_WORDINGS);
        String goal = WebElementSurveyCollector.SURVEY_GOAL_PREFIX + url + viewportDeclaration();
        String loginStateName = envelope != null && envelope.loginStateBound()
                ? envelope.loginStateName() : null;
        return exploreService.create(operatorId, projectId, new ExploreCreateInput(goal, url,
                null, null, loginStateName,
                envelope == null ? null : envelope.method(),
                envelope == null ? null : envelope.maskedJson()));
    }

    /** Declared tiers appended to the goal so the loop and panels read intent. */
    private String viewportDeclaration() {
        List<String> classes = surveyEnvelopeTiers.declared();
        return classes.isEmpty() ? "" : "（视口档：" + String.join(",", classes) + "）";
    }
}
