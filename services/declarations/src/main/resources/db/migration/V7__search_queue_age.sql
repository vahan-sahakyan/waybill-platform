-- how far behind the search index is
ALTER TABLE search_queue ADD COLUMN queued_at timestamptz NOT NULL DEFAULT now();
