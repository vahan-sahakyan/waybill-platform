ALTER TABLE declaration DROP CONSTRAINT declaration_status_check;
ALTER TABLE declaration ADD CONSTRAINT declaration_status_check
    CHECK (status IN ('DRAFT', 'LODGED', 'UNDER_REVIEW', 'ASSESSED', 'PAID', 'RELEASED', 'REJECTED', 'CANCELLED'));
