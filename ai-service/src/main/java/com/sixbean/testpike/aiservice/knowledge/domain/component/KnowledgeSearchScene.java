package com.sixbean.testpike.aiservice.knowledge.domain.component;


public enum KnowledgeSearchScene {

    
    CASE_GEN(5, 0.65),

 
    SIMILARITY(3, 0.80),

    
    LOCATOR(3, 0.75),

    
    BUSINESS(5, 0.70),

    
    FALLBACK(3, 0.70),

    /*
    Picture chapter-candidates (picture-text semantic matching stage): one
    transcribed prototype picture's summary against the document's chapter
    chunks. topK 5 keeps the confirmation queue readable; the similarity
    floor is overridable through llm.search.image-match-threshold and the
    hard booking floor is decided server-side in the link ledger.
    */
    IMAGE_MATCH(5, 0.60);

    private final int defaultTopK;
    private final double defaultThreshold;

    KnowledgeSearchScene(int defaultTopK, double defaultThreshold) {
        this.defaultTopK = defaultTopK;
        this.defaultThreshold = defaultThreshold;
    }

    public int getDefaultTopK() {
        return defaultTopK;
    }

    public double getDefaultThreshold() {
        return defaultThreshold;
    }
}
