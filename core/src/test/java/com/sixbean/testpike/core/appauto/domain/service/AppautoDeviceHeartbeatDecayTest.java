package com.sixbean.testpike.core.appauto.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.appauto.api.dto.AppautoDeviceInput;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Heartbeat reconciliation decay for executor-mounted devices.
 *
 * Mounted rows (adb_address is null) are refreshed only while the executor
 * heartbeat keeps observing them, and the remote probe channel never touches
 * them, so a device unplugged by a host reboot used to stay GREEN forever.
 * The decay pass demotes stale auto-registered rows to UNKNOWN instead of
 * deleting them, and never touches user-registered rows (those are protected
 * baselines) or remote-addressed rows (the probe channel owns those).
 */
@SpringBootTest(classes = CoreApplication.class)
class AppautoDeviceHeartbeatDecayTest {

    private static final String AUTO_LABEL = "source:auto";

    @Autowired
    private AppautoDeviceService deviceService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private long projectId;
    private String serialPrefix;

    @BeforeEach
    void setUp() {
        String code = "dec" + System.nanoTime();
        jdbcTemplate.update("INSERT INTO tp_project (name, code, status) VALUES (?, ?, 1)",
                "decay-test-project-" + code, code);
        projectId = jdbcTemplate.queryForObject("SELECT id FROM tp_project WHERE code = ?",
                Long.class, code);
        serialPrefix = "DECAY-" + System.nanoTime() + "-";
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.update("DELETE FROM tp_appauto_lease_run WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM tp_resource_lease WHERE kind = 'device' AND project_id = ?",
                projectId);
        jdbcTemplate.update("DELETE FROM tp_appauto_device WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM tp_project WHERE id = ?", projectId);
    }

    private long registerMounted(String suffix, List<String> labels, String adbAddress) {
        AppautoDeviceInput input = new AppautoDeviceInput("decay-" + suffix, serialPrefix + suffix,
                adbAddress == null ? "USB" : "ADB", adbAddress, "Pixel 7", "14",
                null, null, labels, null);
        return deviceService.register(projectId, input);
    }

    private String healthOf(long deviceId) {
        return jdbcTemplate.queryForObject(
                "SELECT health_state FROM tp_appauto_device WHERE id = ?", String.class, deviceId);
    }

    private void makeStale(long deviceId) {
        jdbcTemplate.update("UPDATE tp_appauto_device SET last_seen_at = now() - interval '2 hours'"
                + " WHERE id = ?", deviceId);
    }

    @Test
    void staleMountedAutoRowDecaysToUnknownAndStaysInTable() {
        long deviceId = registerMounted("ghost", List.of(AUTO_LABEL), null);
        deviceService.recordProbeResult(deviceId, true);
        assertEquals("GREEN", healthOf(deviceId));
        makeStale(deviceId);

        int decayed = deviceService.decayStaleMountedDevices();

        assertTrue(decayed >= 1, "stale auto-mounted row must be decayed, decayed=" + decayed);
        assertEquals("UNKNOWN", healthOf(deviceId));
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT serial FROM tp_appauto_device WHERE id = ?", String.class, deviceId),
                "decay demotes, it never deletes the row");
    }

    @Test
    void recentlyObservedAutoRowStaysGreen() {
        long deviceId = registerMounted("fresh", List.of(AUTO_LABEL), null);
        deviceService.recordProbeResult(deviceId, true);

        deviceService.decayStaleMountedDevices();

        assertEquals("GREEN", healthOf(deviceId));
    }

    @Test
    void userRegisteredMountedRowIsNeverDecayed() {
        long deviceId = registerMounted("userrow", List.of("lab:own"), null);
        deviceService.recordProbeResult(deviceId, true);
        makeStale(deviceId);

        deviceService.decayStaleMountedDevices();

        assertEquals("GREEN", healthOf(deviceId),
                "rows without the auto-source label are protected user baselines");
    }

    @Test
    void remoteAddressedRowIsLeftToTheProbeChannel() {
        long deviceId = registerMounted("remote", List.of(AUTO_LABEL), "10.9.8.7:5555");
        deviceService.recordProbeResult(deviceId, true);
        makeStale(deviceId);

        deviceService.decayStaleMountedDevices();

        assertEquals("GREEN", healthOf(deviceId),
                "decay only covers mounted rows; adb-addressed rows go through the live probe");
    }

    @Test
    void quarantinedRowKeepsItsFailClosedState() {
        long deviceId = registerMounted("quarantined", List.of(AUTO_LABEL), null);
        jdbcTemplate.update("UPDATE tp_appauto_device SET health_state = 'QUARANTINED'"
                + " WHERE id = ?", deviceId);
        makeStale(deviceId);

        deviceService.decayStaleMountedDevices();

        assertEquals("QUARANTINED", healthOf(deviceId));
    }
}
