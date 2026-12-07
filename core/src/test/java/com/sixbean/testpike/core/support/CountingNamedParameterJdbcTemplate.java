package com.sixbean.testpike.core.support;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Test-support decorator that counts JDBC statements issued through it while
 * delegating every call to the real stack (no mocking). Used to pin batched
 * fetch paths to a constant round-trip count instead of one statement per row.
 */
public class CountingNamedParameterJdbcTemplate extends NamedParameterJdbcTemplate {

    public final AtomicInteger count = new AtomicInteger();

    public CountingNamedParameterJdbcTemplate(JdbcTemplate operations) {
        super(operations);
    }

    @Override
    public <T> T query(String sql, SqlParameterSource parameters, ResultSetExtractor<T> rse) {
        count.incrementAndGet();
        return super.query(sql, parameters, rse);
    }

    @Override
    public void query(String sql, SqlParameterSource parameters, RowCallbackHandler rch) {
        count.incrementAndGet();
        super.query(sql, parameters, rch);
    }

    @Override
    public <T> List<T> query(String sql, SqlParameterSource parameters, RowMapper<T> rowMapper) {
        count.incrementAndGet();
        return super.query(sql, parameters, rowMapper);
    }

    @Override
    public int update(String sql, SqlParameterSource paramSource) {
        count.incrementAndGet();
        return super.update(sql, paramSource);
    }
}
