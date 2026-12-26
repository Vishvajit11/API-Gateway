ALTER TABLE organizations
    ADD COLUMN api_key_hash VARCHAR(64) NULL,
    ADD CONSTRAINT uk_organizations_api_key_hash UNIQUE (api_key_hash);
