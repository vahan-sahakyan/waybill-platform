-- the file itself is in the bucket, under the id
CREATE TABLE document (
    id uuid PRIMARY KEY,
    declaration_id uuid NOT NULL REFERENCES declaration,
    name text NOT NULL,
    type text NOT NULL,
    size bigint NOT NULL CHECK (size > 0),
    sha256 text NOT NULL CHECK (sha256 ~ '^[0-9a-f]{64}$'),
    created_at timestamptz NOT NULL,
    -- empty until the file has arrived
    stored_at timestamptz,
    -- the same file attached twice is one document
    UNIQUE (declaration_id, sha256)
);

CREATE INDEX document_unfinished ON document (created_at) WHERE stored_at IS NULL;
