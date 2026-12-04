package com.sixbean.testpike.core.skill.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.common.domain.component.ZipPackSupport;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;


@Component
public class SkillPackSupport {

    /** Zip entry count limit shared with the common package component. */
    public static final int ZIP_MAX_ENTRIES = ZipPackSupport.ZIP_MAX_ENTRIES;

    /** Zip uncompressed total byte limit shared with the common package component. */
    public static final long ZIP_MAX_UNCOMPRESSED = ZipPackSupport.ZIP_MAX_UNCOMPRESSED;

    /** Upper bound on the number of lines scanned for the closing frontmatter separator. */
    private static final int FRONTMATTER_MAX_LINES = 2000;

    /**
     * Returns the first Markdown entry of the package, which carries the SKILL body.
     */
    public String extractFirstMarkdown(byte[] zipBytes) {
        for (Map.Entry<String, byte[]> entry : ZipPackSupport.readEntries(zipBytes).entrySet()) {
            if (entry.getKey().toLowerCase().endsWith(".md")) {
                return new String(entry.getValue(), StandardCharsets.UTF_8);
            }
        }
        throw new ServiceException(
                "No .md entry found in the zip package (a SKILL package must contain a Markdown file"
                        + " whose name matches the frontmatter name); please fix the package content on the"
                        + " SKILL management page and import it again",
                BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("skill.pack.noMarkdownEntry");
    }

    /**
     * Splits a SKILL Markdown document into its frontmatter map and body, validating both.
     */
    public SkillMarkdownParsed parseMarkdown(String content) {
        if (content == null || content.stripLeading().isEmpty()) {
            throw new ServiceException(
                    "The SKILL file has no content; please edit the skill on the SKILL management page to"
                            + " add a body, or import a valid file",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("skill.pack.emptyContent");
        }
        String text = content.replace("\r\n", "\n");
        List<String> lines = text.lines().toList();
        int i = 0;
        while (i < lines.size() && lines.get(i).isBlank()) {
            i++;
        }
        if (i >= lines.size() || !lines.get(i).trim().equals("---")) {
            throw new ServiceException(
                    "The SKILL file has no YAML frontmatter (the file must start with a metadata block"
                            + " wrapped in --- that carries name/type/stages/scope/version); please complete"
                            + " that structure on the SKILL management page and import it again",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("skill.pack.missingFrontmatter");
        }
        int end = -1;
        for (int j = i + 1; j < lines.size() && j - i <= FRONTMATTER_MAX_LINES; j++) {
            if (lines.get(j).trim().equals("---")) {
                end = j;
                break;
            }
        }
        if (end < 0) {
            throw new ServiceException(
                    "The SKILL frontmatter is not closed (the closing --- separator is missing); please add"
                            + " the closing separator on the SKILL management page and import it again",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("skill.pack.unclosedFrontmatter");
        }
        String yamlBlock = String.join("\n", lines.subList(i + 1, end));
        String body = String.join("\n", lines.subList(end + 1, lines.size())).stripLeading();
        Map<String, Object> meta = parseYaml(yamlBlock);
        validateRequired(meta);
        return new SkillMarkdownParsed(meta, body);
    }

    /**
     * Builds a single-entry SKILL package for market download and test fixtures.
     */
    public static byte[] buildZip(String entryName, String text) {
        return ZipPackSupport.buildZip(entryName, text);
    }

    /**
     * Requires the frontmatter to carry a name and a type inside the known enum.
     */
    private void validateRequired(Map<String, Object> meta) {
        Object name = meta.get("name");
        if (name == null || name.toString().isBlank()) {
            throw new ServiceException(
                    "The frontmatter has no required field name (the SKILL title); please edit the metadata"
                            + " block of this skill on the SKILL management page, fill in name and save",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("skill.pack.missingName");
        }
        Object type = meta.get("type");
        if (type == null) {
            throw new ServiceException(
                    "The frontmatter has no required field type (the SKILL type; options: "
                            + SkillType.allLabels() + "); please fill in one of those types on the"
                            + " SKILL management page and save",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("skill.pack.missingType", SkillType.allLabels());
        }
        int typeCode;
        try {
            typeCode = Integer.parseInt(type.toString().trim());
        } catch (NumberFormatException e) {
            throw new ServiceException(
                    "The frontmatter type \"" + type + "\" is not a valid type (options: "
                            + SkillType.allLabels() + "); please change it to one of those types on the"
                            + " SKILL management page and import it again",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("skill.pack.typeNotNumeric", type, SkillType.allLabels());
        }
        if (SkillType.of(typeCode) == null) {
            throw new ServiceException(
                    "The frontmatter type " + typeCode + " is not a valid option (options: "
                            + SkillType.allLabels() + "); please change it to one of those types on the"
                            + " SKILL management page and import it again",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("skill.pack.typeOutOfRange", typeCode, SkillType.allLabels());
        }
    }

    /**
     * Parses the frontmatter block as a YAML mapping.
     */
    private Map<String, Object> parseYaml(String yamlBlock) {
        try {
            LoaderOptions options = new LoaderOptions();
            options.setAllowDuplicateKeys(false);
            Object loaded = new Yaml(new SafeConstructor(options)).load(yamlBlock);
            if (!(loaded instanceof Map)) {
                throw new ServiceException(
                        "The frontmatter must be a key-value structure (name/type/stages/scope/version);"
                                + " please correct the key structure on the SKILL management page and import"
                                + " it again",
                        BizErrorCode.VALIDATION_ERROR)
                        .withMessageKey("skill.pack.notKeyValue");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) loaded;
            return map;
        } catch (ServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new ServiceException(
                    "Failed to parse the frontmatter YAML: " + rootCauseMessage(e)
                            + "; please check the indentation and colons of the metadata block on the"
                            + " SKILL management page and import it again",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("skill.pack.yamlParseFailed", rootCauseMessage(e));
        }
    }

    private static String rootCauseMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        String msg = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
        return msg.lines().findFirst().orElse(msg);
    }

    /**
     * Reassembles a SKILL Markdown document in the canonical key order.
     */
    public String reconstructMarkdown(Map<String, Object> frontmatter, String body) {
        StringBuilder sb = new StringBuilder("---\n");
        List<String> ordered = new ArrayList<>();
        for (String key : new String[]{"name", "type", "stages", "scope", "version"}) {
            if (frontmatter.containsKey(key)) {
                ordered.add(key);
            }
        }
        for (String key : frontmatter.keySet()) {
            if (!ordered.contains(key)) {
                ordered.add(key);
            }
        }
        for (String key : ordered) {
            sb.append(key).append(": ").append(scalarOrList(frontmatter.get(key))).append('\n');
        }
        sb.append("---\n\n").append(body == null ? "" : body);
        return sb.toString();
    }

    private static String scalarOrList(Object value) {
        if (value instanceof List<?> list) {
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                sb.append(list.get(i));
            }
            return sb.append(']').toString();
        }
        return String.valueOf(value);
    }
}
