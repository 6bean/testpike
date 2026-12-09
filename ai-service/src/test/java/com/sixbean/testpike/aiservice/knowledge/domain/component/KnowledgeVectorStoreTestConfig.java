package com.sixbean.testpike.aiservice.knowledge.domain.component;

import com.sixbean.testpike.aiservice.llm.domain.component.EmbeddingProperties;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * {@link com.sixbean.testpike.aiservice.llm.domain.component.EmbeddingModelAdapter}
 *
 */
@TestConfiguration
public class KnowledgeVectorStoreTestConfig {

    @Bean
    @Primary
    public EmbeddingModel fakeEmbeddingModel(EmbeddingProperties embeddingProperties) {
        // Configured width is the single source: the production vector store
        // bean fails fast when llm.embedding.dimension drifts from the live
        // column, so fake vectors always match the table.
        return new FakeEmbeddingModel(embeddingProperties.getDimension());
    }
}
