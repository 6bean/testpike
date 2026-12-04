package com.sixbean.testpike.core.perf.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.audit.domain.component.Audit;
import com.sixbean.testpike.core.perf.api.dto.PerfWhitelistInput;
import com.sixbean.testpike.core.perf.domain.component.PerfAccessGate;
import com.sixbean.testpike.core.perf.domain.service.PerfWhitelistService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;


@Service
public class PerfWhitelistServiceImpl implements PerfWhitelistService {

    private static final String SELECT_COLUMNS = """
            id, project_id, env_id, max_concurrency, allowed_modes::text AS allowed_modes,
            created_at, updated_at
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public PerfWhitelistServiceImpl(NamedParameterJdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    @Audit(objectType = "perf_whitelist", action = "create", objectId = "#result")
    public long create(long projectId, PerfWhitelistInput input) {
        if (input.envId() == null) {
            throw new ServiceException("Select the perf target environment -- choose one in the environment-whitelist section of the scenario wizard on the Perf Workbench page; if the list is empty, create an environment first under Environment Settings on the project details page", BizErrorCode.VALIDATION_ERROR);
        }
        if (input.maxConcurrency() == null || input.maxConcurrency() <= 0) {
            throw new ServiceException("The registered pressure-tier cap (RPS) must be greater than 0 -- enter a positive integer (e.g. 200) in the environment-whitelist section of the scenario wizard on the Perf Workbench page", BizErrorCode.VALIDATION_ERROR);
        }
        List<String> modes = normalizeModes(input.allowedModes());
        Long envOwn = jdbc.queryForObject("SELECT count(*) FROM tp_project_env WHERE id = :e AND project_id = :p",
                new MapSqlParameterSource("e", input.envId()).addValue("p", projectId), Long.class);
        if (envOwn == null || envOwn == 0) {
            throw new ServiceException("The target environment does not exist or does not belong to this project -- check Environment Settings on the project details page to confirm it belongs to this project, or select another environment and resubmit", BizErrorCode.NOT_FOUND);
        }
        try {
            return jdbc.queryForObject("INSERT INTO tp_perf_whitelist "
                            + "(project_id, env_id, max_concurrency, allowed_modes, created_by) "
                            + "VALUES (:p, :e, :c, CAST(:m AS jsonb), NULL) RETURNING id",
                    new MapSqlParameterSource("p", projectId).addValue("e", input.envId())
                            .addValue("c", input.maxConcurrency()).addValue("m", writeJson(modes)),
                    Long.class);
        } catch (DuplicateKeyException dup) {
            throw new ServiceException("This environment is already on the perf whitelist -- change its pressure-tier cap directly (re-register that row in the environment-whitelist section of the scenario wizard on the Perf Workbench page)",
                    BizErrorCode.RESOURCE_CONFLICT);
        }
    }

    @Override
    @Audit(objectType = "perf_whitelist", action = "delete", objectId = "#id")
    public void delete(long projectId, long id) {
        int deleted = jdbc.update("DELETE FROM tp_perf_whitelist WHERE id = :id AND project_id = :p",
                new MapSqlParameterSource("id", id).addValue("p", projectId));
        if (deleted == 0) {
            throw new ServiceException("The whitelist row does not exist or does not belong to this project -- refresh the environment-whitelist list in the scenario wizard on the Perf Workbench page and retry; if the row is gone it was deleted", BizErrorCode.NOT_FOUND);
        }
    }

    @Override
    public List<Map<String, Object>> list(long projectId) {
        return jdbc.queryForList("SELECT " + SELECT_COLUMNS + " FROM tp_perf_whitelist "
                + "WHERE project_id = :p ORDER BY env_id", new MapSqlParameterSource("p", projectId));
    }

    @Override
    public Map<String, Object> findByEnv(long projectId, long envId) {
        return jdbc.queryForList("SELECT " + SELECT_COLUMNS + " FROM tp_perf_whitelist "
                        + "WHERE project_id = :p AND env_id = :e",
                new MapSqlParameterSource("p", projectId).addValue("e", envId))
                .stream().findFirst().orElse(null);
    }

    private List<String> normalizeModes(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            throw new ServiceException("At least one isolation mode must be registered (shadow table / account namespace / traffic marker) -- go to the environment-whitelist section of the scenario wizard on the Perf Workbench page and select at least one mode",
                    BizErrorCode.VALIDATION_ERROR);
        }
        for (String m : raw) {
            if (!PerfAccessGate.ISOLATION_MODES.contains(m)) {
                throw new ServiceException("Unknown isolation mode \"" + m + "\", allowed values="
                        + String.join("/", PerfAccessGate.ISOLATION_MODES)
                        + " -- pick one of the allowed values in the isolation-mode field of the environment-whitelist section on the Perf Workbench page", BizErrorCode.VALIDATION_ERROR);
            }
        }
        return raw.stream().distinct().sorted().toList();
    }

    private String writeJson(List<String> modes) {
        try {
            return objectMapper.writeValueAsString(modes);
        } catch (Exception impossible) {
            throw new ServiceException("Serializing the isolation modes failed -- retry the submission once in the environment-whitelist section of the scenario wizard on the Perf Workbench page; if it keeps failing, forward this message to a platform admin", BizErrorCode.VALIDATION_ERROR);
        }
    }
}
