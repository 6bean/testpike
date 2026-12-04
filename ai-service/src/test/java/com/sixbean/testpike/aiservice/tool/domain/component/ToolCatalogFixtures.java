package com.sixbean.testpike.aiservice.tool.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.ToolFcAssemblyRemoteItem;

/**
 * Catalog-suite fixture builder: one place that assembles an FC candidate row so
 * every catalog suite builds the same shape (adding a row field means one edit).
 */
final class ToolCatalogFixtures {

    private ToolCatalogFixtures() {
    }

    static ToolFcAssemblyRemoteItem item(long id, String name, String schemaDesc,
                                         String keywordsJson, String description) {
        String schema = "{\"type\":\"object\",\"description\":\"" + schemaDesc + "\"}";
        return new ToolFcAssemblyRemoteItem(id, name, 2, 1, schema, 5000, false, null,
                description, keywordsJson);
    }
}
