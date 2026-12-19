-- declarations to write to the search index again
CREATE TABLE search_queue (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    declaration_id uuid NOT NULL
);

-- a trigger, so that no code path and no manual fix can forget it
CREATE FUNCTION queue_for_search() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO search_queue (declaration_id) VALUES (NEW.id);
    RETURN NULL;
END
$$;

-- drafts are their trader's business
CREATE TRIGGER declaration_changed
    AFTER INSERT OR UPDATE ON declaration
    FOR EACH ROW WHEN (NEW.lodged_at IS NOT NULL)
    EXECUTE FUNCTION queue_for_search();
