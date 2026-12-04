package com.sixbean.testpike.core.appauto.domain.service.impl;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.appauto.api.dto.AppautoAppInfo;
import com.sixbean.testpike.core.appauto.api.dto.AppautoAppInput;
import com.sixbean.testpike.core.appauto.api.dto.AppautoPackageGrantView;
import com.sixbean.testpike.core.appauto.domain.component.AppautoConfigReader;
import com.sixbean.testpike.core.appauto.domain.component.AppautoPlatformWhitelist;
import com.sixbean.testpike.core.appauto.domain.service.AppautoAppService;
import com.sixbean.testpike.core.appauto.infrastructure.dataobject.AppautoApp;
import com.sixbean.testpike.core.audit.domain.component.Audit;
import com.sixbean.testpike.core.executor.api.dto.ExecTaskInfo;
import com.sixbean.testpike.core.executor.domain.component.ArtifactStorage;
import com.sixbean.testpike.core.executor.domain.service.ExecTaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;


@Service
public class AppautoAppServiceImpl implements AppautoAppService {

    private static final Logger log = LoggerFactory.getLogger(AppautoAppServiceImpl.class);

    
    private static final String SCENE_APP_PACKAGE = "app-package";

    
    private static final String ARTIFACT_CONTENT_TYPE = "application/octet-stream";

    private static final String SELECT_COLUMNS =
            "id, project_id, name, package_name, version, platform_code, permission_rule_ref, "
                    + "apk_artifact_key, artifact_size_bytes, artifact_sha256, source, created_at, updated_at";

    private final NamedParameterJdbcTemplate jdbc;
    private final ArtifactStorage artifactStorage;
    private final AppautoConfigReader configReader;
    private final ExecTaskService execTaskService;
    private final AppautoPlatformWhitelist platformWhitelist;

    public AppautoAppServiceImpl(NamedParameterJdbcTemplate jdbc, ArtifactStorage artifactStorage,
                                 AppautoConfigReader configReader, ExecTaskService execTaskService,
                                 AppautoPlatformWhitelist platformWhitelist) {
        this.jdbc = jdbc;
        this.artifactStorage = artifactStorage;
        this.configReader = configReader;
        this.execTaskService = execTaskService;
        this.platformWhitelist = platformWhitelist;
    }

    @Override
    @Audit(objectType = "appauto_app", action = "create", objectId = "#result")
    public long create(long projectId, AppautoAppInput input) {
        if (input == null || input.name() == null || input.name().isBlank()) {
            throw new ServiceException("The app archive is missing its name - fill in the \"App name\""
                    + " field in the create form on the \"App archives\" list and retry",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.app.err.nameRequired");
        }
        if (input.packageName() == null || input.packageName().isBlank()) {
            throw new ServiceException("The app archive is missing its package name - fill in the"
                    + " \"Package name\" field in the create form on the \"App archives\" list and retry",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.app.err.packageNameRequired");
        }
        String platform = normalizePlatform(input.platformCode());
        String version = input.version() == null || input.version().isBlank()
                ? null : input.version().trim();
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("projectId", projectId)
                .addValue("name", input.name().trim())
                .addValue("packageName", input.packageName().trim())
                .addValue("version", version)
                .addValue("platformCode", platform)
                .addValue("permissionRuleRef", blankToNull(input.permissionRuleRef()));
        try {
            List<Long> inserted = jdbc.queryForList(
                    "INSERT INTO tp_appauto_app (project_id, name, package_name, version, platform_code, "
                            + "permission_rule_ref, source) "
                            + "VALUES (:projectId, :name, :packageName, :version, :platformCode, "
                            + ":permissionRuleRef, 'MANUAL') "
                            + (version == null ? "" : "ON CONFLICT (project_id, package_name, version) DO NOTHING ")
                            + "RETURNING id",
                    params, Long.class);
            if (!inserted.isEmpty()) {
                return inserted.get(0);
            }
            return overwriteExisting(params);
        } catch (DuplicateKeyException e) {
            return overwriteExisting(params);
        }
    }

    
    private long overwriteExisting(MapSqlParameterSource params) {
        String matchVersion = params.getValue("version") == null
                ? "version IS NULL" : "version = :version";
        List<Long> existing = jdbc.queryForList(
                "SELECT id FROM tp_appauto_app WHERE project_id = :projectId "
                        + "AND package_name = :packageName AND " + matchVersion,
                params, Long.class);
        if (existing.isEmpty()) {
            throw new ServiceException("An app archive with the same package name and version already"
                    + " exists - check the existing entry on the \"App archives\" list, then retry with a"
                    + " different version", BizErrorCode.RESOURCE_CONFLICT)
                    .withMessageKey("appauto.app.err.archiveConflict");
        }
        long id = existing.get(0);
        jdbc.update("UPDATE tp_appauto_app SET name = :name, platform_code = :platformCode, "
                        + "permission_rule_ref = :permissionRuleRef, updated_at = now() WHERE id = :id",
                params.addValue("id", id));
        return id;
    }

    @Override
    public AppautoAppInfo get(long id) {
        return toInfo(requireApp(id));
    }

    @Override
    public List<AppautoAppInfo> list(long projectId) {
        return queryInfos("project_id = :projectId",
                new MapSqlParameterSource("projectId", projectId));
    }

    @Override
    @Audit(objectType = "appauto_app", action = "upload-package", objectId = "#id")
    public String uploadPackage(long id, byte[] content, String fileName) {
        AppautoApp app = requireApp(id);
        if (content == null || content.length == 0) {
            throw new ServiceException("The package file is empty - choose the installer file again"
                    + " with the \"Upload package\" action on the \"App archives\" list",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.app.err.packageEmpty");
        }
        long maxBytes = configReader.pkgMaxSizeBytes();
        if (content.length > maxBytes) {
            throw new ServiceException("The package file is " + content.length + " bytes, above the"
                    + " upload limit of " + maxBytes + " bytes - upload a package within the limit, or"
                    + " raise appauto.pkg-max-size on the \"System settings\" page and retry",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.app.err.packageTooLarge", content.length, maxBytes);
        }
        String safeName = fileName == null || fileName.isBlank() ? "app-package.bin" : fileName;
        String objectKey = artifactStorage.buildProjectObjectKey(
                app.getProjectId(), SCENE_APP_PACKAGE, safeName);
        artifactStorage.putBytesForProject(app.getProjectId(), objectKey, content, ARTIFACT_CONTENT_TYPE);
        jdbc.update("UPDATE tp_appauto_app SET apk_artifact_key = :key, artifact_size_bytes = :size, "
                        + "artifact_sha256 = :sha, updated_at = now() WHERE id = :id",
                new MapSqlParameterSource()
                        .addValue("key", objectKey)
                        .addValue("size", (long) content.length)
                        .addValue("sha", sha256Hex(content))
                        .addValue("id", id));
        String previousKey = app.getApkArtifactKey();
        if (previousKey != null && !previousKey.isBlank() && !previousKey.equals(objectKey)) {
            artifactStorage.deleteQuietly(previousKey);
        }
        log.info("App package artifact archived: appId={} key={} size={}", id, objectKey, content.length);
        return objectKey;
    }

    @Override
    @Audit(objectType = "appauto_app", action = "delete", objectId = "#id")
    public void delete(long id) {
        AppautoApp app = requireApp(id);
        jdbc.update("DELETE FROM tp_appauto_app WHERE id = :id",
                new MapSqlParameterSource("id", id));
        if (app.getApkArtifactKey() != null && !app.getApkArtifactKey().isBlank()) {
            artifactStorage.deleteQuietly(app.getApkArtifactKey());
        }
    }

    @Override
    public AppautoPackageGrantView grantPackageDownload(long taskId, Object artifactRef) {
        ExecTaskInfo task = execTaskService.get(taskId);
        AppautoApp app = resolveArchive(task.projectId(), artifactRef);
        String objectKey = app.getApkArtifactKey();
        if (objectKey == null || objectKey.isBlank()) {
            throw new ServiceException("The app archive \"" + app.getName() + "\" (id=" + app.getId()
                    + ") has no uploaded package artifact yet - upload one for this archive on the"
                    + " \"App archives\" list first, then retry", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.app.err.packageNotUploaded", app.getName(), app.getId());
        }
        return new AppautoPackageGrantView(app.getId(), app.getProjectId(), app.getPackageName(),
                app.getVersion(), fileNameOf(objectKey), artifactStorage.grantViewUrl(objectKey),
                app.getArtifactSha256(), app.getArtifactSizeBytes());
    }

    
    private AppautoApp resolveArchive(long projectId, Object artifactRef) {
        String ref = artifactRef == null ? "" : String.valueOf(artifactRef).trim();
        if (ref.isEmpty()) {
            throw new ServiceException("The package source reference (artifactRef) is empty - enter the"
                    + " archive id or package name in the dispatch parameters (copy it from the"
                    + " \"App archives\" list)", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.app.err.artifactRefRequired");
        }
        if (ref.chars().allMatch(Character::isDigit)) {
            AppautoApp app = requireApp(Long.parseLong(ref));
            if (app.getProjectId() == null || app.getProjectId() != projectId) {
                throw new ServiceException("The app archive (id=" + app.getId() + ") does not belong to"
                        + " the task project (id=" + projectId + "), so cross-project downloads are"
                        + " refused - select an archive of this project on the \"App archives\" list",
                        BizErrorCode.NOT_FOUND)
                        .withMessageKey("appauto.app.err.archiveForeignProject", app.getId(), projectId);
            }
            return app;
        }
        List<AppautoApp> rows = jdbc.query("SELECT " + SELECT_COLUMNS + " FROM tp_appauto_app"
                        + " WHERE project_id = :pid AND package_name = :pkg"
                        + " AND apk_artifact_key IS NOT NULL AND apk_artifact_key <> ''"
                        + " ORDER BY id DESC LIMIT 1",
                new MapSqlParameterSource().addValue("pid", projectId).addValue("pkg", ref),
                new BeanPropertyRowMapper<>(AppautoApp.class));
        if (rows.isEmpty()) {
            throw new ServiceException("No app archive named \"" + ref + "\" with an uploaded package"
                    + " artifact exists in this project - create the archive and run \"Upload package\""
                    + " on the \"App archives\" list, then retry", BizErrorCode.NOT_FOUND)
                    .withMessageKey("appauto.app.err.packageNameNotFound", ref);
        }
        return rows.get(0);
    }

    
    private static String fileNameOf(String objectKey) {
        int idx = objectKey.lastIndexOf('/');
        return idx >= 0 && idx < objectKey.length() - 1 ? objectKey.substring(idx + 1) : objectKey;
    }

    
    private AppautoApp requireApp(long id) {
        List<AppautoApp> rows = jdbc.query("SELECT " + SELECT_COLUMNS + " FROM tp_appauto_app WHERE id = :id",
                new MapSqlParameterSource("id", id), new BeanPropertyRowMapper<>(AppautoApp.class));
        if (rows.isEmpty()) {
            throw new ServiceException("The app archive was not found (id=" + id + ") - refresh the"
                    + " \"App archives\" list to confirm the archive still exists, then retry",
                    BizErrorCode.NOT_FOUND)
                    .withMessageKey("appauto.app.err.notFound", id);
        }
        return rows.get(0);
    }

    
    private List<AppautoAppInfo> queryInfos(String where, MapSqlParameterSource params) {
        List<AppautoApp> rows = jdbc.query(
                "SELECT " + SELECT_COLUMNS + " FROM tp_appauto_app WHERE " + where + " ORDER BY id DESC",
                params, new BeanPropertyRowMapper<>(AppautoApp.class));
        return rows.stream().map(AppautoAppServiceImpl::toInfo).toList();
    }

 
    private String normalizePlatform(String raw) {
        return platformWhitelist.normalize(raw);
    }

    private static AppautoAppInfo toInfo(AppautoApp app) {
        return new AppautoAppInfo(app.getId(), app.getProjectId(), app.getName(), app.getPackageName(),
                app.getVersion(), app.getPlatformCode(), app.getPermissionRuleRef(), app.getApkArtifactKey(),
                app.getArtifactSizeBytes(), app.getArtifactSha256(), app.getSource(),
                app.getCreatedAt(), app.getUpdatedAt());
    }

    
    private static String sha256Hex(byte[] content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            StringBuilder sb = new StringBuilder(64);
            for (byte b : digest.digest(content)) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("The JVM lacks the SHA-256 digest algorithm", e);
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
