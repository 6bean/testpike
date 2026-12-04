package com.sixbean.testpike.core.dbconnection.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;


@Component
public class DialectRegistry {

    
    public record Dialect(String urlPrefix, String driverClass, String label) {
    }

    private static final Map<String, Dialect> DIALECTS = new LinkedHashMap<>();

    static {
        DIALECTS.put("pg", new Dialect("jdbc:postgresql:", "org.postgresql.Driver", "PostgreSQL"));
        DIALECTS.put("mysql", new Dialect("jdbc:mysql:", "com.mysql.cj.jdbc.Driver", "MySQL"));
    }

    
    public Set<String> supported() {
        return DIALECTS.keySet();
    }

    
    public Dialect require(String dialect) {
        Dialect entry = dialect == null ? null : DIALECTS.get(dialect.trim().toLowerCase());
        if (entry == null) {
            throw new ServiceException("不支持的数据库方言「" + dialect + "」，当前支持："
                    + String.join("、", DIALECTS.values().stream().map(Dialect::label).toList())
                    + "——请在「数据源管理」编辑该连接，把方言改成上述支持项之一后重新保存",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("dbconnection.dialect.unsupported", dialect, String.join("、", DIALECTS.values().stream().map(Dialect::label).toList())); // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
        }
        return entry;
    }

    
    public void assertUrlMatches(String dialect, String jdbcUrl) {
        Dialect entry = require(dialect);
        if (jdbcUrl == null || !jdbcUrl.trim().toLowerCase().startsWith(entry.urlPrefix())) {
            throw new ServiceException("JDBC 地址与方言 " + entry.label()
                    + " 不匹配（" + dialect + " 须以 " + entry.urlPrefix() + " 开头）"
                    + "——请在「数据源管理」把连接地址改成该前缀开头的完整串，"
                    + "示例：jdbc:postgresql://主机:5432/库名（PostgreSQL）、jdbc:mysql://主机:3306/库名（MySQL）",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("dbconnection.dialect.url_mismatch", entry.label(), dialect, entry.urlPrefix());
        }
    }
}
