package com.sixbean.testpike.core.favorite.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the favorites surface: the per-user item
 * limit and an unsupported entity type.
 *
 * <p>Every sentence names the offending value, quotes the on-screen entry that
 * repairs it and states the next action. Each refusal carries its stable
 * dictionary key plus positional values; the English sentence stays as the
 * fallback for clients that cannot render the key.
 *
 * <p>Quoted UI labels must match the shipped wording of the workbench panel.
 * Keep them in sync when the screens change.
 */
public final class FavoriteRefusals {

    private FavoriteRefusals() {
    }

    public static ServiceException limitReached(int maxFavorites) {
        String message = "The favorites list already holds " + maxFavorites
                + " items, its maximum, so this one was not saved - open \"My Favorites\" on the"
                + " workbench, remove the items you no longer pin, then favorite this object again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("favorite.limit", String.valueOf(maxFavorites));
    }

    public static ServiceException typeNotSupported(String entityType) {
        String message = "The object type \"" + entityType + "\" cannot be favorited; supported:"
                + " case, requirement, defect and project - open the detail page of a supported"
                + " object and click the star in its top-right corner to favorite it";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("favorite.type", String.valueOf(entityType));
    }
}
