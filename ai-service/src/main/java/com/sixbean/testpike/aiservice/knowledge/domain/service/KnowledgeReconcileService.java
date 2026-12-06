package com.sixbean.testpike.aiservice.knowledge.domain.service;

import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeReconcileResult;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeRebuildListener;


public interface KnowledgeReconcileService {

    
    KnowledgeReconcileResult reconcile();

 
    KnowledgeReconcileResult rebuildAll();

    /**
     * Full rebuild that reports each document it walked, so an asynchronous
     * caller can show progress while the work is in flight. Rows whose content
     * and embedding signature are unchanged are skipped.
     */
    KnowledgeReconcileResult rebuildAll(KnowledgeRebuildListener listener);

    /**
     * Full rebuild with an explicit force switch: {@code forceAll=true}
     * re-embeds every active row even when nothing changed (operator suspicion
     * of a corrupted vector or provider-side drift), {@code false} keeps the
     * incremental skip.
     */
    KnowledgeReconcileResult rebuildAll(boolean forceAll, KnowledgeRebuildListener listener);
}
