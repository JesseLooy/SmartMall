CREATE EXTENSION IF NOT EXISTS vector;
CREATE TABLE IF NOT EXISTS ai_product_embedding (
  product_id INTEGER NOT NULL,
  model VARCHAR(160) NOT NULL,
  embedding VECTOR(768) NOT NULL,
  PRIMARY KEY(product_id,model)
);
CREATE INDEX IF NOT EXISTS idx_product_embedding_cosine
  ON ai_product_embedding USING hnsw(embedding vector_cosine_ops);
-- If EMBEDDING_DIMENSIONS changes, migrate/rebuild this column and index before reindexing.
