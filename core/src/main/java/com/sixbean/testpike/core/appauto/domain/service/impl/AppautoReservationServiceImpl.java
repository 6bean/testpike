package com.sixbean.testpike.core.appauto.domain.service.impl;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.util.LocaleBundleText;
import com.sixbean.testpike.core.appauto.api.dto.AppautoReservationInput;
import com.sixbean.testpike.core.appauto.api.dto.AppautoReservationView;
import com.sixbean.testpike.core.appauto.domain.component.AppautoConfigReader;
import com.sixbean.testpike.core.appauto.domain.service.AppautoReservationService;
import com.sixbean.testpike.core.notification.api.dto.NotificationCreateInput;
import com.sixbean.testpike.core.notification.domain.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;


@Service
public class AppautoReservationServiceImpl implements AppautoReservationService {

    private static final Logger log = LoggerFactory.getLogger(AppautoReservationServiceImpl.class);

    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

    private static final String BUNDLE = "locales.appauto-reservation";

    // Values persisted into tp_appauto_reservation.release_reason and shown verbatim in the
    // reservation detail; there is no locale key channel for stored reason text yet.
    private static final String REASON_UNSPECIFIED = "未填事由"; // no-cjk-keep: stored data value
    private static final String REASON_UNFILLED = "未填理由"; // no-cjk-keep: stored data value
    private static final String REASON_RELEASED_BY_HOLDER = "主动归还"; // no-cjk-keep: stored data value
    private static final String REASON_CANCELLED_BY_HOLDER = "取消预约"; // no-cjk-keep: stored data value
    private static final String REASON_REJECTED_BY_APPROVER = "审批驳回"; // no-cjk-keep: stored data value
    private static final String REASON_SWEEP_WINDOW_PASSED = "预约时间窗已到期，系统自动释放设备占用"; // no-cjk-keep: stored data value
    private static final String REASON_SWEEP_APPROVAL_TIMEOUT = "预约待审批超过时间窗未处理，系统自动释放"; // no-cjk-keep: stored data value

    
    private static final String SELECT_COLUMNS = """
            r.id, r.project_id, r.device_id, r.batch_id, r.holder_user_id,
            COALESCE(NULLIF(u.display_name, ''), u.username) AS holder_name,
            r.starts_at, r.ends_at, r.state, r.reason,
            r.approved_by, r.approved_at, r.released_at, r.release_reason, r.created_at
            """;

    private static final RowMapper<AppautoReservationView> VIEW_MAPPER = (rs, rowNum) ->
            new AppautoReservationView(
                    rs.getLong("id"),
                    (Long) rs.getObject("project_id"),
                    rs.getLong("device_id"),
                    (Long) rs.getObject("batch_id"),
                    rs.getLong("holder_user_id"),
                    rs.getString("holder_name"),
                    rs.getObject("starts_at", LocalDateTime.class),
                    rs.getObject("ends_at", LocalDateTime.class),
                    rs.getString("state"),
                    rs.getString("reason"),
                    (Long) rs.getObject("approved_by"),
                    rs.getObject("approved_at", LocalDateTime.class),
                    rs.getObject("released_at", LocalDateTime.class),
                    rs.getString("release_reason"),
                    rs.getObject("created_at", LocalDateTime.class));

    private final NamedParameterJdbcTemplate jdbc;
    private final AppautoConfigReader configReader;
    private final NotificationService notificationService;

    public AppautoReservationServiceImpl(NamedParameterJdbcTemplate jdbc,
                                         AppautoConfigReader configReader,
                                         NotificationService notificationService) {
        this.jdbc = jdbc;
        this.configReader = configReader;
        this.notificationService = notificationService;
    }

    @Override
    public AppautoReservationView create(AppautoReservationInput input) {
        validate(input);
        requireDeviceExists(input.deviceId());
        rejectIfConflicting(input);
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("project_id", input.projectId())
                .addValue("device_id", input.deviceId())
                .addValue("batch_id", input.batchId())
                .addValue("holder_user_id", input.holderUserId())
                .addValue("starts_at", input.startsAt())
                .addValue("ends_at", input.endsAt())
                .addValue("reason", trimToNull(input.reason()));
        params.addValue("state",
                configReader.reservationApprovalRequired() ? "PENDING_APPROVAL" : "ACTIVE");
        Long id = jdbc.queryForObject(
                "INSERT INTO tp_appauto_reservation (project_id, device_id, batch_id,"
                        + " holder_user_id, starts_at, ends_at, state, reason)"
                        + " VALUES (:project_id, :device_id, :batch_id, :holder_user_id,"
                        + " :starts_at, :ends_at, :state, :reason) RETURNING id",
                params, Long.class);
        return get(id);
    }

    @Override
    public AppautoReservationView get(long id) {
        List<AppautoReservationView> rows = jdbc.query(
                "SELECT " + SELECT_COLUMNS + " FROM tp_appauto_reservation r"
                        + " JOIN tp_user u ON u.id = r.holder_user_id WHERE r.id = :id",
                new MapSqlParameterSource("id", id), VIEW_MAPPER);
        if (rows.isEmpty()) {
            throw new ServiceException("Reservation " + id + " does not exist or has been deleted;"
                    + " check the number in the \"Device reservation calendar\" list, or click"
                    + " \"New reservation\" to submit again",
                    BizErrorCode.NOT_FOUND)
                    .withMessageKey("appauto.reservation.err.notFound", id);
        }
        return rows.get(0);
    }

    @Override
    public AppautoReservationView release(long id, String reason) {
        int flipped = jdbc.update(
                "UPDATE tp_appauto_reservation SET state = 'RELEASED',"
                        + " released_at = now(), release_reason = :reason,"
                        + " updated_at = now()"
                        + " WHERE id = :id AND state IN ('PENDING_APPROVAL', 'ACTIVE')",
                new MapSqlParameterSource("id", id)
                        .addValue("reason", blankFallback(reason, REASON_RELEASED_BY_HOLDER)));
        return finishTransition(id, flipped);
    }

    @Override
    public AppautoReservationView cancel(long id, String reason) {
        int flipped = jdbc.update(
                "UPDATE tp_appauto_reservation SET state = 'CANCELLED',"
                        + " released_at = now(), release_reason = :reason,"
                        + " updated_at = now()"
                        + " WHERE id = :id AND state IN ('PENDING_APPROVAL', 'ACTIVE')",
                new MapSqlParameterSource("id", id)
                        .addValue("reason", blankFallback(reason, REASON_CANCELLED_BY_HOLDER)));
        return finishTransition(id, flipped);
    }

 
    private AppautoReservationView finishTransition(long id, int flipped) {
        if (flipped == 0) {
            AppautoReservationView current = get(id);
            throw new ServiceException("Reservation " + id + " is already in state "
                    + current.state() + ", so this action cannot be repeated; check the current"
                    + " state of that row in the \"Device reservation calendar\" and retry",
                    BizErrorCode.STATE_MACHINE_REJECT)
                    .withMessageKey("appauto.reservation.err.alreadyTerminal",
                            current.state(), id);
        }
        return get(id);
    }

    @Override
    public AppautoReservationView approve(long id, long approverUserId) {
        int flipped = jdbc.update(
                "UPDATE tp_appauto_reservation SET state = 'ACTIVE', "
                        + " approved_by = :approver, approved_at = now(), updated_at = now()"
                        + " WHERE id = :id AND state = 'PENDING_APPROVAL'",
                new MapSqlParameterSource("id", id).addValue("approver", approverUserId));
        if (flipped == 0) {
            AppautoReservationView current = get(id);
            throw new ServiceException("Reservation " + id + " is in state " + current.state()
                    + "; only a reservation pending approval can be approved. Check the state"
                    + " and approve the pending row in the device reservation calendar",
                    BizErrorCode.STATE_MACHINE_REJECT)
                    .withMessageKey("appauto.reservation.err.approveOnlyPending",
                            current.state(), id);
        }
        AppautoReservationView approved = get(id);
        notifyHolder(approved.holderUserId(), approved.projectId(), "RESERVATION_APPROVED",
                LocaleBundleText.text(BUNDLE, "notify.approved.title"),
                LocaleBundleText.text(BUNDLE, "notify.approved.body",
                        String.valueOf(approved.deviceId()), String.valueOf(approved.id()),
                        HHMM.format(approved.startsAt()), HHMM.format(approved.endsAt())),
                "RESERVATION_APPROVED:" + id);
        return approved;
    }

    @Override
    public AppautoReservationView reject(long id, long approverUserId, String reason) {
        int flipped = jdbc.update(
                "UPDATE tp_appauto_reservation SET state = 'REJECTED',"
                        + " approved_by = :approver, approved_at = now(),"
                        + " released_at = now(), release_reason = :reason, updated_at = now()"
                        + " WHERE id = :id AND state = 'PENDING_APPROVAL'",
                new MapSqlParameterSource("id", id)
                        .addValue("approver", approverUserId)
                        .addValue("reason", blankFallback(reason, REASON_REJECTED_BY_APPROVER)));
        if (flipped == 0) {
            AppautoReservationView current = get(id);
            throw new ServiceException("Reservation " + id + " is in state " + current.state()
                    + "; only a reservation pending approval can be rejected. Check the state"
                    + " and reject the pending row in the device reservation calendar",
                    BizErrorCode.STATE_MACHINE_REJECT)
                    .withMessageKey("appauto.reservation.err.rejectOnlyPending",
                            current.state(), id);
        }
        AppautoReservationView rejected = get(id);
        notifyHolder(rejected.holderUserId(), rejected.projectId(), "RESERVATION_REJECTED",
                LocaleBundleText.text(BUNDLE, "notify.rejected.title"),
                LocaleBundleText.text(BUNDLE, "notify.rejected.body",
                        String.valueOf(rejected.deviceId()), String.valueOf(rejected.id()),
                        HHMM.format(rejected.startsAt()), HHMM.format(rejected.endsAt()),
                        blankFallback(rejected.releaseReason(), REASON_UNFILLED)),
                "RESERVATION_REJECTED:" + id);
        return rejected;
    }

    
    @Override
    public int sweepExpired() {
        int graceMinutes = configReader.reservationOverrunGraceMinutes();
        MapSqlParameterSource sweepParams = new MapSqlParameterSource("grace", graceMinutes);
        List<AppautoReservationView> expiringActive = jdbc.query(
                "SELECT " + SELECT_COLUMNS + " FROM tp_appauto_reservation r"
                        + " JOIN tp_user u ON u.id = r.holder_user_id"
                        + " WHERE r.state = 'ACTIVE'"
                        + " AND r.ends_at < now() - make_interval(mins => :grace)",
                sweepParams, VIEW_MAPPER);
        int sweptActive = jdbc.update(
                "UPDATE tp_appauto_reservation SET state = 'EXPIRED',"
                        + " released_at = now(),"
                        + " release_reason = '" + REASON_SWEEP_WINDOW_PASSED + "',"
                        + " updated_at = now()"
                        + " WHERE state = 'ACTIVE'"
                        + " AND ends_at < now() - make_interval(mins => :grace)",
                sweepParams);
        List<AppautoReservationView> expiringPending = jdbc.query(
                "SELECT " + SELECT_COLUMNS + " FROM tp_appauto_reservation r"
                        + " JOIN tp_user u ON u.id = r.holder_user_id"
                        + " WHERE r.state = 'PENDING_APPROVAL' AND r.ends_at < now()",
                new MapSqlParameterSource(), VIEW_MAPPER);
        int sweptPending = jdbc.update(
                "UPDATE tp_appauto_reservation SET state = 'EXPIRED',"
                        + " released_at = now(),"
                        + " release_reason = '" + REASON_SWEEP_APPROVAL_TIMEOUT + "',"
                        + " updated_at = now()"
                        + " WHERE state = 'PENDING_APPROVAL' AND ends_at < now()",
                new MapSqlParameterSource());
        for (AppautoReservationView v : expiringActive) {
            notifyHolder(v.holderUserId(), v.projectId(), "RESERVATION_EXPIRED",
                    LocaleBundleText.text(BUNDLE, "notify.expired.title"),
                    LocaleBundleText.text(BUNDLE, "notify.expired.body",
                            String.valueOf(v.deviceId()), String.valueOf(v.id()),
                            HHMM.format(v.startsAt()), HHMM.format(v.endsAt())),
                    "RESERVATION_EXPIRED:" + v.id());
        }
        for (AppautoReservationView v : expiringPending) {
            notifyHolder(v.holderUserId(), v.projectId(), "RESERVATION_EXPIRED",
                    LocaleBundleText.text(BUNDLE, "notify.sweptPending.title"),
                    LocaleBundleText.text(BUNDLE, "notify.sweptPending.body",
                            String.valueOf(v.deviceId()), String.valueOf(v.id()),
                            HHMM.format(v.startsAt()), HHMM.format(v.endsAt())),
                    "RESERVATION_EXPIRED:" + v.id());
        }
        return sweptActive + sweptPending;
    }

    
    @Override
    public List<AppautoReservationView> list(Long deviceId, Long projectId, Long batchId,
                                             boolean includeTerminal) {
        StringBuilder sql = new StringBuilder("SELECT ").append(SELECT_COLUMNS)
                .append(" FROM tp_appauto_reservation r")
                .append(" JOIN tp_user u ON u.id = r.holder_user_id WHERE 1 = 1 ");
        MapSqlParameterSource params = new MapSqlParameterSource();
        if (deviceId != null) {
            sql.append("AND r.device_id = :deviceId ");
            params.addValue("deviceId", deviceId);
        }
        if (projectId != null) {
            sql.append("AND r.project_id = :projectId ");
            params.addValue("projectId", projectId);
        }
        if (batchId != null) {
            sql.append("AND r.batch_id = :batchId ");
            params.addValue("batchId", batchId);
        }
        if (!includeTerminal) {
            sql.append("AND r.state IN ('PENDING_APPROVAL', 'ACTIVE') ");
        }
        sql.append("ORDER BY r.starts_at, r.id LIMIT 200");
        return jdbc.query(sql.toString(), params, VIEW_MAPPER);
    }

    
    @Override
    public AppautoReservationView bindBatch(long id, Long batchId) {
        AppautoReservationView current = get(id);
        rejectUnlessBindable(current, id);
        if (batchId != null) {
            Long batchProjectId;
            try {
                batchProjectId = jdbc.queryForObject(
                        "SELECT project_id FROM tp_exec_batch WHERE id = :id",
                        new MapSqlParameterSource("id", batchId), Long.class);
            } catch (org.springframework.dao.EmptyResultDataAccessException e) {
                throw new ServiceException("Batch " + batchId + " does not exist or has been"
                        + " deleted; check the batch list on the execution batches page",
                        BizErrorCode.NOT_FOUND)
                        .withMessageKey("appauto.reservation.err.batchNotFound", batchId);
            }
            if (current.projectId() != null && batchProjectId != null
                    && !current.projectId().equals(batchProjectId)) {
                throw new ServiceException("The batch and the reservation belong to different"
                        + " projects (reservation project " + current.projectId() + ", batch"
                        + " project " + batchProjectId + "), so they cannot be bound; switch the"
                        + " header to the reservation project and pick a batch of the same project"
                        + " on the \"Execution Batches\" page", BizErrorCode.RESOURCE_CONFLICT)
                        .withMessageKey("appauto.reservation.err.batchProjectMismatch",
                                current.projectId(), batchProjectId);
            }
        }
        int flipped = jdbc.update(
                "UPDATE tp_appauto_reservation SET batch_id = :batchId, updated_at = now() "
                        + "WHERE id = :id AND state IN ('PENDING_APPROVAL', 'ACTIVE')",
                new MapSqlParameterSource("id", id).addValue("batchId", batchId));
        if (flipped == 0) {
            rejectUnlessBindable(get(id), id);
        }
        return get(id);
    }

    private void rejectUnlessBindable(AppautoReservationView current, long id) {
        if (!"PENDING_APPROVAL".equals(current.state()) && !"ACTIVE".equals(current.state())) {
            throw new ServiceException("Reservation " + id + " is in state " + current.state()
                    + "; only a pending-approval or active reservation can bind a batch. Edit the"
                    + " binding on that row in the \"Device reservation calendar\" and pick the"
                    + " batch on the \"Execution Batches\" page",
                    BizErrorCode.STATE_MACHINE_REJECT)
                    .withMessageKey("appauto.reservation.err.bindOnlyPendingOrActive",
                            current.state(), id);
        }
    }

    private void validate(AppautoReservationInput input) {
        if (input.startsAt() == null || input.endsAt() == null) {
            throw new ServiceException("Reservation start and end time are both required (the"
                    + " window is the only basis for the conflict check); open \"New reservation\""
                    + " on the \"Device reservation calendar\" and fill in the window",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.reservation.err.windowRequired");
        }
        if (!input.endsAt().isAfter(input.startsAt())) {
            throw new ServiceException("Reservation end time must be later than the start time"
                    + " (received window " + input.startsAt() + " to " + input.endsAt()
                    + ", which is inverted or zero-length); open \"New reservation\" on the"
                    + " \"Device reservation calendar\" and select the window again",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.reservation.err.windowInverted",
                            input.startsAt(), input.endsAt());
        }
        if (input.holderUserId() <= 0) {
            throw new ServiceException("Reservation holder is required (the conflict message has"
                    + " to name the holder); pick the holder in the \"Holder\" field of the"
                    + " \"New reservation\" form", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.reservation.err.holderRequired");
        }
    }

    private void requireDeviceExists(long deviceId) {
        Long found = jdbc.queryForObject(
                "SELECT COUNT(*) FROM tp_appauto_device WHERE id = :id",
                new MapSqlParameterSource("id", deviceId), Long.class);
        if (found == null || found == 0) {
            throw new ServiceException("Device " + deviceId + " does not exist or has been"
                    + " deleted; check the device list on the device wall page before selecting"
                    + " the device", BizErrorCode.NOT_FOUND)
                    .withMessageKey("appauto.reservation.err.deviceNotFound", deviceId);
        }
    }

    
    private void rejectIfConflicting(AppautoReservationInput input) {
        List<AppautoReservationConflictRow> conflicts = jdbc.query(
                "SELECT r.id, r.holder_user_id, r.starts_at, r.ends_at, r.reason,"
                        + " COALESCE(NULLIF(u.display_name, ''), u.username) AS holder_name,"
                        + " (SELECT MAX(l.expires_at) FROM tp_appauto_lease_run l"
                        + "  WHERE l.device_id = r.device_id AND l.state = 'ACTIVE')"
                        + "   AS active_lease_expires"
                        + " FROM tp_appauto_reservation r"
                        + " JOIN tp_user u ON u.id = r.holder_user_id"
                        + " WHERE r.device_id = :device_id"
                        + " AND r.state IN ('PENDING_APPROVAL', 'ACTIVE')"
                        + " AND :starts < r.ends_at AND r.starts_at < :ends"
                        + " ORDER BY r.starts_at LIMIT 1",
                new MapSqlParameterSource("device_id", input.deviceId())
                        .addValue("starts", input.startsAt())
                        .addValue("ends", input.endsAt()),
                (rs, rowNum) -> new AppautoReservationConflictRow(
                        rs.getLong("id"),
                        rs.getString("holder_name"),
                        rs.getObject("starts_at", LocalDateTime.class),
                        rs.getObject("ends_at", LocalDateTime.class),
                        rs.getString("reason"),
                        rs.getObject("active_lease_expires", LocalDateTime.class)));
        if (conflicts.isEmpty()) {
            return;
        }
        AppautoReservationConflictRow c = conflicts.get(0);
        LocalDateTime estimate = c.endsAt();
        if (c.activeLeaseExpires() != null && c.activeLeaseExpires().isAfter(estimate)) {
            estimate = c.activeLeaseExpires();
        }
        throw new ServiceException("Device is already reserved from "
                + HHMM.format(c.startsAt()) + " to " + HHMM.format(c.endsAt()) + " by "
                + c.holderName() + " (reservation " + c.id() + ", reason: "
                + blankFallback(c.reason(), REASON_UNSPECIFIED)
                + "); expected release around " + HHMM.format(estimate)
                + ". Check the device reservation calendar page for another window, or the"
                + " device wall page for another device", BizErrorCode.RESOURCE_CONFLICT)
                .withMessageKey("appauto.reservation.err.deviceConflict",
                        HHMM.format(c.startsAt()), HHMM.format(c.endsAt()), c.holderName(),
                        c.id(), blankFallback(c.reason(), REASON_UNSPECIFIED),
                        HHMM.format(estimate));
    }

 
    private void notifyHolder(long userId, Long projectId, String eventType,
                              String title, String content, String dedupKey) {
        try {
            notificationService.create(new NotificationCreateInput(
                    userId, projectId, eventType, title, content, dedupKey));
        } catch (Exception e) {
            log.warn("Failed to send the reservation notification (recipient id={} event={}): {}",
                    userId, eventType, e.getMessage());
        }
    }

    private static String trimToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String blankFallback(String s, String fallback) {
        String t = trimToNull(s);
        return t == null ? fallback : t;
    }

}
