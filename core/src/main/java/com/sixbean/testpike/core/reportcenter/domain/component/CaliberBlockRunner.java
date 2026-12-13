package com.sixbean.testpike.core.reportcenter.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.report.CaliberDefinition;
import com.sixbean.testpike.common.report.CaliberQuery;
import com.sixbean.testpike.common.report.CaliberService;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Executes one registered caliber and assembles its payload block
 * ({display_name, version, value|rows}).
 *
 * <p>Single source for every caliber execution consumer — the snapshot builder here
 * and the program overview aggregation. A second copy of this pipeline would drift
 * the moment either side changes its block shape, so consumers assemble parameters
 * only and delegate run + block assembly to this component.
 */
@Component
public class CaliberBlockRunner {

    private final NamedParameterJdbcTemplate named;
    private final ObjectMapper objectMapper;

    public CaliberBlockRunner(NamedParameterJdbcTemplate named, ObjectMapper objectMapper) {
        this.named = named;
        this.objectMapper = objectMapper;
    }

    /**
     * Snapshot parameter channel (single source): builds the caliber params map
     * limited to the declared keys, shared by the on-demand snapshot builder and
     * the grouped sweep fetch. Undeclared caliber params fail fast with the same
     * registry-refusal sentence key as before.
     */
    public Map<String, Object> snapshotParams(String code, Long projectId, Object projectIds,
                                              LocalDateTime fromTime, LocalDateTime toTime) {
        Map<String, Object> params = new HashMap<>();
        for (String p : CaliberService.require(code).namedParams()) {
            switch (p) {
                case "projectId" -> params.put(p, projectId);
                case "projectIds" -> params.put(p, projectIds);
                case "fromTime" -> params.put(p, fromTime);
                case "toTime" -> params.put(p, toTime);
                default -> throw new ServiceException(
                        "report snapshot does not carry caliber param: " + code + "." + p
                                + " - please check the caliber registry wiring for this code and"
                                + " re-generate the snapshot from the report center page",
                        BizErrorCode.INTERNAL_ERROR).withMessageKey("report.scope.code_unsupported", code, p);
            }
        }
        return params;
    }

    /** Scalar family: one value row; NULL data = JSON null (no divide-by-zero errors). */
    public ObjectNode scalarBlock(String code, Map<String, Object> params) {
        CaliberQuery query = CaliberService.resolve(code, params);
        BigDecimal value = named.query(query.sql(), new MapSqlParameterSource(query.params()),
                rs -> rs.next() ? rs.getBigDecimal("value") : null);
        return scalarBlockFrom(code, value);
    }

    /**
     * Assembles the scalar block around an already-fetched value. Single source
     * for the block shape, shared by the per-project fetch above and the
     * grouped sweep fetch (a copied block shape would drift silently).
     */
    public ObjectNode scalarBlockFrom(String code, BigDecimal value) {
        CaliberDefinition def = CaliberService.require(code);
        ObjectNode block = objectMapper.createObjectNode();
        block.put("display_name", def.displayName());
        block.put("version", def.version());
        block.putPOJO("value", value);
        return block;
    }

    /** Distribution family: value/extra rows (which codes distribute stays caller-side). */
    public ObjectNode distributionBlock(String code, Map<String, Object> params) {
        CaliberQuery query = CaliberService.resolve(code, params);
        List<Map<String, Object>> rows = named.query(query.sql(),
                new MapSqlParameterSource(query.params()),
                (rs, n) -> distributionRow(rs.getString("value"), rs.getString("extra")));
        return distributionBlockFrom(code, rows);
    }

    /** Assembles the distribution block around already-fetched rows (see scalarBlockFrom). */
    public ObjectNode distributionBlockFrom(String code, List<Map<String, Object>> rows) {
        CaliberDefinition def = CaliberService.require(code);
        ObjectNode block = objectMapper.createObjectNode();
        block.put("display_name", def.displayName());
        block.put("version", def.version());
        block.set("rows", objectMapper.valueToTree(rows));
        return block;
    }

    /**
     * One distribution row. A remainder bucket carries a NULL value (it is the
     * "not in any bucket" row), so the row map must accept nulls; Map.of throws.
     */
    public static Map<String, Object> distributionRow(String value, String extra) {
        Map<String, Object> row = new java.util.LinkedHashMap<>();
        row.put("value", value);
        row.put("extra", extra);
        return row;
    }
}
