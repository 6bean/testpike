-- Incremental rebuild support for the knowledge ledger: remember what was
-- embedded so an unchanged row can be skipped instead of re-embedded.
ALTER TABLE public.tp_knowledge_doc
    ADD COLUMN IF NOT EXISTS content_hash VARCHAR(64),
    ADD COLUMN IF NOT EXISTS embedding_signature VARCHAR(128),
    ADD COLUMN IF NOT EXISTS vectorized_at TIMESTAMP;

COMMENT ON COLUMN public.tp_knowledge_doc.content_hash IS 'SHA-256 of content at the last successful vectorization; rebuild skips rows whose hash is unchanged';
COMMENT ON COLUMN public.tp_knowledge_doc.embedding_signature IS 'Digest of the embedding model, dimension and chunking parameters in force at the last successful vectorization';
COMMENT ON COLUMN public.tp_knowledge_doc.vectorized_at IS 'Time of the last successful vectorization of this row';
