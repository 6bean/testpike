package com.sixbean.testpike.core.appauto.domain.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.appauto.api.dto.AppautoDeviceInput;
import com.sixbean.testpike.core.appauto.api.dto.AppautoDeviceInfo;
import com.sixbean.testpike.core.appauto.api.dto.AppautoLeaseRunView;
import com.sixbean.testpike.core.appauto.domain.service.AppautoDeviceService;
import com.sixbean.testpike.core.appauto.domain.component.AppautoLeaseRunRecorder;
import com.sixbean.testpike.core.appauto.domain.component.AppautoConfigReader;
import com.sixbean.testpike.core.appauto.domain.component.AppautoDeviceLabelFilter;
import com.sixbean.testpike.core.appauto.domain.component.AppautoPlatformWhitelist;
import com.sixbean.testpike.core.appauto.domain.component.RemoteAdbConnectivityProbe;
import com.sixbean.testpike.core.appauto.infrastructure.dataobject.AppautoDevice;
import com.sixbean.testpike.core.appauto.infrastructure.dataobject.AppautoLeaseRun;
import com.sixbean.testpike.core.audit.api.dto.AuditLogInput;
import com.sixbean.testpike.core.audit.domain.component.Audit;
import com.sixbean.testpike.core.audit.domain.component.OperatorContext;
import com.sixbean.testpike.core.audit.domain.service.AuditLogService;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;


@Service
public class AppautoDeviceServiceImpl implements AppautoDeviceService {

 
    static final Set<String> DEVICE_TYPES = Set.of("EMULATOR", "ADB", "USB", "POS", "PDA");

 
    static final String KEY_QUARANTINE_FAILURES = "appauto.device-quarantine-failures";

    static final int DEFAULT_QUARANTINE_FAILURES = 3;

    private static final String STATE_QUARANTINED = "QUARANTINED";

    private static final Logger log = LoggerFactory.getLogger(AppautoDeviceServiceImpl.class);

    private static final String SELECT_COLUMNS = """
            id, project_id, name, serial, device_type, adb_address, model, os_version,
            resolution, dpi, labels::text AS labels_json, health_state,
            consecutive_failures, last_seen_at, last_overheat_at, created_at, updated_at,
            platform
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final ConfigService configService;
    private final ObjectMapper objectMapper;
    private final AppautoLeaseRunRecorder leaseRunRecorder;
    private final AuditLogService auditLogService;
    private final AppautoPlatformWhitelist platformWhitelist;
    private final AppautoConfigReader configReader;
    private final RemoteAdbConnectivityProbe connectivityProbe;
    private final AppautoDeviceLabelFilter labelFilter;

    public AppautoDeviceServiceImpl(NamedParameterJdbcTemplate jdbc, ConfigService configService,
                                    ObjectMapper objectMapper, AppautoLeaseRunRecorder leaseRunRecorder,
                                    AuditLogService auditLogService,
                                    AppautoPlatformWhitelist platformWhitelist,
                                    AppautoConfigReader configReader,
                                    RemoteAdbConnectivityProbe connectivityProbe,
                                    AppautoDeviceLabelFilter labelFilter) {
        this.jdbc = jdbc;
        this.configService = configService;
        this.objectMapper = objectMapper;
        this.leaseRunRecorder = leaseRunRecorder;
        this.auditLogService = auditLogService;
        this.platformWhitelist = platformWhitelist;
        this.configReader = configReader;
        this.connectivityProbe = connectivityProbe;
        this.labelFilter = labelFilter;
    }

    @Override
    @Audit(objectType = "appauto_device", action = "create", objectId = "#result")
    public long register(Long projectId, AppautoDeviceInput input) {
        validate(input);
        MapSqlParameterSource params = writeParams(projectId, input);
        List<Long> inserted = jdbc.queryForList("INSERT INTO tp_appauto_device "
                        + "(project_id, name, serial, device_type, adb_address, model, os_version, "
                        + "resolution, dpi, labels, platform) "
                        + "VALUES (:pid, :name, :serial, :type, :adb, :model, :os, :res, :dpi, "
                        + "CAST(:labels AS jsonb), :platform) "
                        + "ON CONFLICT (serial) DO NOTHING RETURNING id",
                params, Long.class);
        if (!inserted.isEmpty()) {
            return inserted.get(0);
        }
        Long existing = jdbc.queryForObject("SELECT id FROM tp_appauto_device "
                        + "WHERE serial = :serial",
                params, Long.class);
        return existing == null ? 0L : existing;
    }

    @Override
    @Audit(objectType = "appauto_device", action = "update", objectId = "#id")
    public void update(long id, AppautoDeviceInput input) {
        AppautoDevice device = findOr404(id);
        validate(input);
        try {
            jdbc.update("UPDATE tp_appauto_device SET name = :name, serial = :serial, "
                    + "device_type = :type, adb_address = :adb, model = :model, os_version = :os, "
                    + "resolution = :res, dpi = :dpi, labels = CAST(:labels AS jsonb), "
                    + "platform = :platform, updated_at = now() WHERE id = :id",
                    writeParams(device.getProjectId(), input).addValue("id", id));
        } catch (DuplicateKeyException e) {
            throw duplicateSerialRefusal(input.serial().trim(), device.getProjectId(), id);
        }
    }

    @Override
    public AppautoDeviceInfo get(long id) {
        AppautoDevice device = findOr404(id);
        AppautoDeviceInfo info = toInfo(device);
        if (info.projectId() == null) {
            try {
                auditLogService.record(new AuditLogInput(OperatorContext.currentOperatorId(), null,
                        "appauto_device", String.valueOf(id), "view", null,
                        Map.of("serial", info.serial(), "name", info.name())));
            } catch (Exception e) {
                log.warn("Failed to record the read audit for a shared-seat device (read is not"
                        + " blocked): id={} err={}", id, e.getMessage());
            }
        }
        return info;
    }

    @Override
    public List<AppautoDeviceInfo> list(long projectId, String label) {
        MapSqlParameterSource params = new MapSqlParameterSource("pid", projectId);
        String where = "(project_id = :pid OR project_id IS NULL)";
        if (label != null && !label.isBlank()) {
            where += labelFilter.containmentPredicate();
            params.addValue(labelFilter.paramName(), labelFilter.containsValue(label));
        }
        return findRows(where, params).stream().map(this::toInfo).toList();
    }

    @Override
    public void recordProbeResult(long id, boolean success) {
        AppautoDevice device = findOr404(id);
        if (STATE_QUARANTINED.equals(device.getHealthState())) {
            return;
        }
        if (success) {
            jdbc.update("UPDATE tp_appauto_device SET health_state = 'GREEN', "
                    + "consecutive_failures = 0, last_seen_at = now(), updated_at = now() "
                    + "WHERE id = :id", new MapSqlParameterSource("id", id));
            return;
        }
        int failures = device.getConsecutiveFailures() + 1;
        jdbc.update("UPDATE tp_appauto_device SET health_state = :state, "
                + "consecutive_failures = :f, updated_at = now() WHERE id = :id",
                new MapSqlParameterSource("state", healthAfterFailures(failures))
                        .addValue("f", failures).addValue("id", id));
    }

    @Override
    public int probeRemoteDevices() {
        List<AppautoDevice> rows = jdbc.query("SELECT " + SELECT_COLUMNS
                        + " FROM tp_appauto_device WHERE device_type = 'ADB'"
                        + " AND adb_address IS NOT NULL AND health_state <> 'QUARANTINED'",
                new MapSqlParameterSource(), new BeanPropertyRowMapper<>(AppautoDevice.class));
        int timeoutMs = configReader.deviceProbeTimeoutMs();
        for (AppautoDevice device : rows) {
            recordProbeResult(device.getId(),
                    connectivityProbe.reachable(device.getAdbAddress(), timeoutMs));
        }
        return rows.size();
    }

    @Override
    public int decayStaleMountedDevices() {
        int windowSeconds = configReader.deviceSeenWindowSeconds();
        int decayed = jdbc.update("""
                UPDATE tp_appauto_device
                   SET health_state = 'UNKNOWN', updated_at = now()
                 WHERE adb_address IS NULL
                   AND health_state = 'GREEN'
                   AND (last_seen_at IS NULL
                        OR last_seen_at < now() - make_interval(secs => :window))
                   AND labels @> CAST(:autoNeedle AS jsonb)
                """, new MapSqlParameterSource("window", windowSeconds)
                        .addValue("autoNeedle", "[\"source:auto\"]"));
        if (decayed > 0) {
            log.info("Mounted device decay: {} auto-registered rows demoted to UNKNOWN "
                    + "after the {}s unseen window", decayed, windowSeconds);
        }
        return decayed;
    }

    @Override
    @Audit(objectType = "appauto_device", action = "unquarantine", objectId = "#id")
    public void unquarantine(long id) {
        findOr404(id);
        jdbc.update("UPDATE tp_appauto_device SET health_state = 'UNKNOWN', "
                + "consecutive_failures = 0, updated_at = now() WHERE id = :id",
                new MapSqlParameterSource("id", id));
    }

    @Override
    @Audit(objectType = "appauto_device", action = "delete", objectId = "#id")
    @Transactional
    public void delete(long id) {
        AppautoDevice device = findOr404(id);
        String holder = leaseRunRecorder.activeHolderAnyTier(device.getSerial());
        if (holder != null) {
            throw new ServiceException("Device \"" + device.getName() + "\" is leased by executor \""
                    + holder + "\"; wait for that task to release the lease, then delete the record"
                    + " in the \"Device wall\" list", BizErrorCode.STATE_MACHINE_REJECT)
                    .withMessageKey("appauto.wall.err.deleteWhileLeased",
                            device.getName(), holder);
        }
        jdbc.update("DELETE FROM tp_appauto_lease_run WHERE device_id = :id",
                new MapSqlParameterSource("id", id));
        jdbc.update("DELETE FROM tp_appauto_device WHERE id = :id",
                new MapSqlParameterSource("id", id));
    }

    @Override
    public void acquireLease(long deviceId, Long batchId, String holderExecutorId) {
        acquireLease(deviceId, null, batchId, holderExecutorId);
    }

    @Override
    @Audit(objectType = "appauto_device", action = "lease-acquire", objectId = "#deviceId")
    public void acquireLease(long deviceId, Long borrowerProjectId, Long batchId, String holderExecutorId) {
        AppautoDevice device = findOr404(deviceId);
        Long flowProject = borrowerProjectId != null ? borrowerProjectId : device.getProjectId();
        if (flowProject == null) {
                    throw new ServiceException("Leasing a shared-seat device needs the owning project"
                            + " (which project is using it); start the lease from that project's device"
                            + " wall, or pass the owning project when dispatching an execution batch",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.wall.err.leaseProjectRequired");
        }
        leaseRunRecorder.acquire(deviceId, flowProject, device.getSerial(),
                batchId, holderExecutorId);
    }

    @Override
    @Audit(objectType = "appauto_device", action = "lease-release", objectId = "#deviceId")
    public void releaseLease(long deviceId, String holderExecutorId, String reason) {
        AppautoDevice device = findOr404(deviceId);
        leaseRunRecorder.release(deviceId, device.getSerial(), holderExecutorId, reason);
    }

    @Override
    @Audit(objectType = "appauto_device", action = "lease-renew", objectId = "#deviceId")
    public boolean renewLease(long deviceId, String holderExecutorId) {
        AppautoDevice device = findOr404(deviceId);
        return leaseRunRecorder.renew(device.getSerial(), holderExecutorId);
    }

    @Override
    public int sweepExpiredDeviceLeases() {
        return leaseRunRecorder.sweepExpired();
    }

    @Override
    public List<AppautoLeaseRunView> listLeaseRuns(long deviceId) {
        findOr404(deviceId);
        return jdbc.query("SELECT id, device_id, project_id, batch_id, holder_executor_id, state,"
                        + " acquired_at, expires_at, released_at, release_reason"
                        + " FROM tp_appauto_lease_run WHERE device_id = :deviceId"
                        + " ORDER BY id DESC",
                new MapSqlParameterSource("deviceId", deviceId),
                new BeanPropertyRowMapper<>(AppautoLeaseRun.class))
                .stream()
                .map(r -> new AppautoLeaseRunView(r.getId(), r.getDeviceId(), r.getProjectId(),
                        r.getBatchId(), r.getHolderExecutorId(), r.getState(), r.getAcquiredAt(),
                        r.getExpiresAt(), r.getReleasedAt(), r.getReleaseReason()))
                .toList();
    }


 
    String healthAfterFailures(int failures) {
        if (failures >= quarantineThreshold()) {
            return STATE_QUARANTINED;
        }
        return failures >= 2 ? "RED" : "YELLOW";
    }

    
    ServiceException duplicateSerialRefusal(String serial, Long ownerProjectId, long selfId) {
        List<AppautoDevice> rows = findRows("serial = :serial AND id <> :selfId",
                new MapSqlParameterSource("serial", serial).addValue("selfId", selfId));
        if (rows.isEmpty()) {
            return new ServiceException("Serial \"" + serial + "\" was registered by another"
                    + " device just now; check the asset ledger first, then use another serial in the"
                    + " \"Register device\" form",
                    BizErrorCode.RESOURCE_CONFLICT)
                    .withMessageKey("appauto.wall.err.duplicateSerialOther", serial);
        }
        Long holder = rows.get(0).getProjectId();
        if (holder == null) {
            return new ServiceException("Serial \"" + serial + "\" is held by the shared device \""
                    + rows.get(0).getName() + "\"; shared seats are managed by an administrator, so"
                    + " pick another serial in the \"Register device\" form",
                    BizErrorCode.RESOURCE_CONFLICT)
                    .withMessageKey("appauto.wall.err.duplicateSerialShared",
                            serial, rows.get(0).getName());
        }
        if (holder.equals(ownerProjectId)) {
            return new ServiceException("Serial \"" + serial + "\" is already registered by another"
                    + " device of this project; check the asset ledger first, then use another serial"
                    + " in the \"Edit device\" form",
                    BizErrorCode.RESOURCE_CONFLICT)
                    .withMessageKey("appauto.wall.err.duplicateSerialSameProject", serial);
        }
        List<String> names = jdbc.queryForList("SELECT name FROM tp_project WHERE id = :pid",
                new MapSqlParameterSource("pid", holder), String.class);
        String project = names.isEmpty() ? String.valueOf(holder) : names.get(0);
        return new ServiceException("Serial \"" + serial + "\" is registered by a device of project \""
                + project + "\"; to share it across projects change the record into a shared seat"
                + " in the \"Edit device\" form (contact the administrator), or use another serial",
                BizErrorCode.RESOURCE_CONFLICT)
                .withMessageKey("appauto.wall.err.duplicateSerialOtherProject", serial, project);
    }

    
    int quarantineThreshold() {
        String raw = configService.getValue(KEY_QUARANTINE_FAILURES,
                String.valueOf(DEFAULT_QUARANTINE_FAILURES));
        try {
            int parsed = Integer.parseInt(raw.trim());
            return parsed > 0 ? parsed : DEFAULT_QUARANTINE_FAILURES;
        } catch (NumberFormatException e) {
            return DEFAULT_QUARANTINE_FAILURES;
        }
    }

    private void validate(AppautoDeviceInput input) {
        if (input.name() == null || input.name().isBlank()) {
            throw new ServiceException("Device name is required; fill \"Device name\" in the"
                    + " \"Register device\" or \"Edit device\" form of the device wall",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.wall.err.nameRequired");
        }
        if (input.serial() == null || input.serial().isBlank()) {
            throw new ServiceException("Device serial is required; it is the globally unique"
                    + " registration anchor, so fill \"Serial\" in the \"Register device\" or"
                    + " \"Edit device\" form",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.wall.err.serialRequired");
        }
        if (input.deviceType() == null || !DEVICE_TYPES.contains(normalizeType(input.deviceType()))) {
            throw new ServiceException("Device type must be one of EMULATOR/ADB/USB/POS/PDA;"
                    + " received \"" + input.deviceType()
                    + "\" - pick again in the \"Device type\" field of the form",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.wall.err.deviceTypeInvalid", input.deviceType());
        }
        if ("ADB".equals(normalizeType(input.deviceType()))
                && (input.adbAddress() == null || input.adbAddress().isBlank())) {
            throw new ServiceException("ADB remote devices must carry an access address"
                    + " (ip:port, the source used for probing and reconnect); fill \"ADB address\""
                    + " in the \"Register device\" or \"Edit device\" form",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.wall.err.adbAddressRequired");
        }
        if ("ADB".equals(normalizeType(input.deviceType()))
                && input.adbAddress() != null && !input.adbAddress().isBlank()
                && !RemoteAdbConnectivityProbe.isValidHostPort(input.adbAddress())) {
            throw new ServiceException("ADB address must use the host:port form; received \""
                    + input.adbAddress() + "\" - change \"ADB address\" into host:port form"
                    + " (example: 192.0.2.50:5555, port 1-65535)",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.wall.err.adbAddressFormat", input.adbAddress());
        }
        if (input.dpi() != null && input.dpi() <= 0) {
            throw new ServiceException("Screen DPI must be a positive number (leave it empty when"
                    + " unknown); fill a positive integer in \"Screen DPI\" or leave it empty",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.wall.err.dpiInvalid");
        }
    }

    private MapSqlParameterSource writeParams(Long projectId, AppautoDeviceInput input) {
        return new MapSqlParameterSource()
                .addValue("pid", projectId)
                .addValue("name", input.name().trim())
                .addValue("serial", input.serial().trim())
                .addValue("type", normalizeType(input.deviceType()))
                .addValue("adb", trimToNull(input.adbAddress()))
                .addValue("model", trimToNull(input.model()))
                .addValue("os", trimToNull(input.osVersion()))
                .addValue("res", trimToNull(input.resolution()))
                .addValue("dpi", input.dpi())
                .addValue("labels", writeLabels(input.labels()))
                .addValue("platform", platformWhitelist.normalize(input.platform()));
    }

    private String writeLabels(List<String> labels) {
        try {
            return objectMapper.writeValueAsString(labels == null ? List.of() : labels);
        } catch (JsonProcessingException e) {
            throw new ServiceException("Device group labels could not be serialized; remove special"
                    + " characters in the group labels field of the register form and retry, or"
                    + " contact the administrator if it keeps failing",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.wall.err.labelsSerializeFailed");
        }
    }

    private List<String> readLabels(String labelsJson) {
        if (labelsJson == null || labelsJson.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(labelsJson, new TypeReference<List<String>>() {
            });
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }

    private static String normalizeType(String type) {
        return type == null ? "" : type.trim().toUpperCase();
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private AppautoDevice findOr404(long id) {
        List<AppautoDevice> rows = findRows("id = :id", new MapSqlParameterSource("id", id));
        if (rows.isEmpty()) {
            throw new ServiceException("Device does not exist (it may have been deleted); check the"
                    + " \"Device wall\" list to confirm the record",
                    BizErrorCode.NOT_FOUND)
                    .withMessageKey("appauto.wall.err.notFound");
        }
        return rows.get(0);
    }

    private List<AppautoDevice> findRows(String where, MapSqlParameterSource params) {
        return jdbc.query("SELECT " + SELECT_COLUMNS + " FROM tp_appauto_device WHERE " + where,
                params, new BeanPropertyRowMapper<>(AppautoDevice.class));
    }

    private AppautoDeviceInfo toInfo(AppautoDevice d) {
        return new AppautoDeviceInfo(d.getId(), d.getProjectId(), d.getName(), d.getSerial(),
                d.getDeviceType(), d.getAdbAddress(), d.getModel(), d.getOsVersion(),
                d.getResolution(), d.getDpi(), readLabels(d.getLabelsJson()), d.getHealthState(),
                d.getConsecutiveFailures(), d.getLastSeenAt(), d.getLastOverheatAt(),
                d.getCreatedAt(), d.getUpdatedAt(), d.getPlatform());
    }
}
