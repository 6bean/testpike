package com.sixbean.testpike.core.appauto.domain.component;

import com.sixbean.testpike.common.util.LocaleBundleText;
import com.sixbean.testpike.core.notification.api.dto.NotificationCreateInput;
import com.sixbean.testpike.core.notification.domain.component.AdminAlertRecipients;
import com.sixbean.testpike.core.notification.domain.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;


@Component
public class DevicePerfIngestor {

    private static final Logger log = LoggerFactory.getLogger(DevicePerfIngestor.class);
    private static final DateTimeFormatter DAY_WINDOW = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final String BUNDLE = "locales.appauto-device-perf";

    private final NotificationService notificationService;
    private final AdminAlertRecipients adminAlertRecipients;
    private final NamedParameterJdbcTemplate jdbc;
    private final AppautoConfigReader appautoConfigReader;

    public DevicePerfIngestor(NotificationService notificationService,
                              AdminAlertRecipients adminAlertRecipients,
                              NamedParameterJdbcTemplate jdbc,
                              AppautoConfigReader appautoConfigReader) {
        this.notificationService = notificationService;
        this.adminAlertRecipients = adminAlertRecipients;
        this.jdbc = jdbc;
        this.appautoConfigReader = appautoConfigReader;
    }

    
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void ingest(List<?> rows) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        int tempMax = appautoConfigReader.deviceTempMaxC();
        int hotWindow = appautoConfigReader.deviceHotWindowMinutes();
        int cpuFullPct = appautoConfigReader.deviceCpuFullPct();
        for (Object row : rows) {
            if (!(row instanceof Map<?, ?> map)) {
                continue;
            }
            noteCrashEvents(map);
            String serial = text(map.get("serial"));
            if (serial.isBlank()) {
                continue;
            }
            Double last = num(map.get("lastTempC"));
            Double peak = num(map.get("maxTempC"));
            double breach = Math.max(last == null ? Double.NEGATIVE_INFINITY : last,
                    peak == null ? Double.NEGATIVE_INFINITY : peak);
            if (Double.isInfinite(breach) || breach < tempMax) {
                continue;
            }
            Double maxCpu = num(map.get("maxCpuPct"));
            Long taskId = id(map.get("taskId"));
            if (taskId != null && maxCpu != null && maxCpu >= cpuFullPct) {
                String throttleNote = bundle("note.throttle.body",
                        display(peak), String.valueOf(tempMax), display(maxCpu));
                appendTaskNote(taskId, bundle("note.throttle.marker"), throttleNote);
            }
            jdbc.update("UPDATE tp_appauto_device SET last_overheat_at = now(), updated_at = now() "
                            + "WHERE serial = :serial",
                    new MapSqlParameterSource("serial", serial));
            String title = bundle("alert.title");
            String content = bundle("alert.body", serial, display(last), display(peak),
                    String.valueOf(tempMax), String.valueOf(hotWindow));
            String dedup = "DEVICE_OVERHEAT:" + serial + ":" + LocalDate.now().format(DAY_WINDOW);
            for (Long adminId : adminAlertRecipients.adminUserIds()) {
                try {
                    notificationService.create(new NotificationCreateInput(
                            adminId, null, "DEVICE_OVERHEAT", title, content,
                            dedup + ":" + adminId));
                } catch (Exception e) {
                    log.warn("DEVICE_OVERHEAT notification failed (recipient id={}): {}",
                            adminId, e.getMessage());
                }
            }
        }
    }

    private static String display(Double value) {
        if (value == null) {
            return bundle("value.unreported");
        }
        return value == Math.floor(value) && !Double.isInfinite(value)
                ? String.valueOf(value.longValue()) : String.valueOf(value);
    }

    private static String bundle(String key, Object... args) {
        return LocaleBundleText.text(BUNDLE, key, args);
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    
    private static Long id(Object value) {
        if (value instanceof Number n) {
            return n.longValue();
        }
        try {
            return value == null ? null : Long.valueOf(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    
    private void noteCrashEvents(Map<?, ?> map) {
        Long taskId = id(map.get("taskId"));
        if (taskId == null || !(map.get("crashes") instanceof List<?> events) || events.isEmpty()) {
            return;
        }
        StringBuilder note = new StringBuilder(
                bundle("note.crash.prefix", String.valueOf(events.size())));
        for (Object event : events) {
            if (event instanceof Map<?, ?> ev) {
                note.append(bundle("note.crash.item",
                        text(ev.get("kind")), text(ev.get("detail"))));
            }
        }
        note.append(bundle("note.crash.suffix"));
        String text = note.toString();
        appendTaskNote(taskId, text, text);
    }

    
    private void appendTaskNote(long taskId, String marker, String note) {
        List<String> current = jdbc.queryForList(
                "SELECT error_detail FROM tp_exec_task WHERE id = :id",
                new MapSqlParameterSource("id", taskId), String.class);
        if (current.isEmpty()) {
            return;
        }
        String detail = current.get(0);
        if (detail != null && detail.contains(marker)) {
            return;
        }
        String merged = detail == null || detail.isBlank()
                ? note : detail + "；" + note;
        if (merged.length() > 1000) {
            merged = merged.substring(0, 1000);
        }
        jdbc.update("UPDATE tp_exec_task SET error_detail = :detail, updated_at = now() "
                        + "WHERE id = :id",
                new MapSqlParameterSource("detail", merged).addValue("id", taskId));
    }

    private static Double num(Object value) {
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        try {
            return value == null ? null : Double.valueOf(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
