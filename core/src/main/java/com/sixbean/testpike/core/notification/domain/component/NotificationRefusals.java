package com.sixbean.testpike.core.notification.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for creating a notification and for saving
 * notification preferences: the four create-form fields (recipient, event type,
 * title, body) are validated before a row is written, and the preference batch
 * is validated per event switch before any change is stored.
 *
 * <p>Every sentence names the offending value, quotes the on-screen entry that
 * repairs it and states the next action. Each refusal carries its stable
 * dictionary key plus positional values, so the interface layer renders the
 * sentence in the user's language; the English sentence stays as the fallback
 * for clients that cannot render the key.
 *
 * <p>Quoted UI labels must match the shipped wording of the notification
 * center and its preference panel. Keep them in sync when the screen changes.
 */
public final class NotificationRefusals {

    private NotificationRefusals() {
    }

    public static ServiceException recipientRequired() {
        String message = "The notification has no valid recipient (userId must be a"
                + " positive account id), so it would never be delivered. Select a real"
                + " account in the create form and retry (User management page).";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("notification.create.recipient_required");
    }

    public static ServiceException eventTypeRequired() {
        String message = "The notification has no event type (eventType is empty), so"
                + " routing and preference filters cannot apply. Pick a registered event"
                + " type from the list in the Notification center preferences panel and"
                + " retry (Notification preferences panel).";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("notification.create.event_type_required");
    }

    public static ServiceException titleInvalid() {
        String message = "The notification title is empty or longer than 200 characters,"
                + " so the inbox row cannot be rendered. Trim it to one sentence that"
                + " states what happened, format: batch case generation finished with 12"
                + " cases awaiting review, then retry (Notification center).";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("notification.create.title_invalid");
    }

    public static ServiceException contentRequired() {
        String message = "The notification body is empty (content is blank), so the"
                + " recipient cannot tell what happened or what to do next. Add what"
                + " happened, the affected object and the next step, then retry"
                + " (Notification center).";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("notification.create.content_required");
    }

    public static ServiceException batchesEmpty() {
        String message = "The preference save request carries no switch at all (empty"
                + " list), so nothing would be stored. Keep at least one switch in the"
                + " batch and retry (Notification preferences panel).";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("notification.prefs.batches_empty");
    }

    public static ServiceException eventTypeUnknown(String eventType) {
        String message = "The notification preference names an unknown event type (\""
                + eventType + "\"), so the switch cannot be matched to a registered"
                + " event. Pick an event from the list shown in the Notification"
                + " preferences panel and retry (Notification preferences panel).";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("notification.prefs.event_type_unknown", eventType);
    }

    public static ServiceException eventTypeDuplicated(String eventType) {
        String message = "The same preference batch lists event type \"" + eventType
                + "\" more than once, so the last switch would silently win. Remove the"
                + " duplicate row and retry (Notification preferences panel).";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("notification.prefs.event_type_duplicated", eventType);
    }

    public static ServiceException forcedEventLocked(String eventType) {
        String message = "Event type \"" + eventType + "\" is a security notification that"
                + " must stay on, so it cannot be unsubscribed. Leave that switch enabled"
                + " and retry (Notification preferences panel).";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("notification.prefs.forced_event_locked", eventType);
    }
}
