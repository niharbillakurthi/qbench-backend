-- TipTap rich text, keywords, custom pages, live search.

ALTER TABLE modules
    ADD COLUMN auto_link_keywords TINYINT(1) NOT NULL DEFAULT 1 AFTER cover_alt,
    ADD COLUMN keyword_never_link JSON NULL AFTER auto_link_keywords;

CREATE TABLE rich_text_migration (
    module_id BIGINT NOT NULL,
    blocks_converted INT NOT NULL,
    migrated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (module_id),
    CONSTRAINT fk_rich_text_migration_module FOREIGN KEY (module_id) REFERENCES modules (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE keywords (
    id BIGINT NOT NULL AUTO_INCREMENT,
    slug VARCHAR(160) NOT NULL,
    term VARCHAR(200) NOT NULL,
    aliases JSON NULL,
    short_definition VARCHAR(300) NOT NULL DEFAULT '',
    category VARCHAR(120) NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    landing_page_enabled TINYINT(1) NOT NULL DEFAULT 0,
    created_by BIGINT NULL,
    updated_by BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    version INT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_keywords_slug (slug),
    CONSTRAINT chk_keywords_status CHECK (status IN ('DRAFT', 'PUBLISHED')),
    KEY idx_keywords_status_term (status, term)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE pages (
    id BIGINT NOT NULL AUTO_INCREMENT,
    slug VARCHAR(160) NOT NULL,
    title VARCHAR(200) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    seo_title VARCHAR(200) NULL,
    seo_description VARCHAR(500) NULL,
    show_in_header TINYINT(1) NOT NULL DEFAULT 0,
    show_in_footer TINYINT(1) NOT NULL DEFAULT 0,
    sort_order INT NOT NULL DEFAULT 0,
    row_version INT NOT NULL DEFAULT 0,
    created_by BIGINT NULL,
    updated_by BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    deleted_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_pages_slug (slug),
    CONSTRAINT chk_pages_status CHECK (status IN ('DRAFT', 'PUBLISHED')),
    KEY idx_pages_nav (show_in_header, show_in_footer, sort_order)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE page_note_versions (
    id BIGINT NOT NULL AUTO_INCREMENT,
    page_id BIGINT NOT NULL,
    version INT NOT NULL,
    label VARCHAR(120) NULL,
    blocks_json JSON NOT NULL,
    published TINYINT(1) NOT NULL DEFAULT 0,
    created_by BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_page_note_version (page_id, version),
    CONSTRAINT fk_page_note_page FOREIGN KEY (page_id) REFERENCES pages (id),
    KEY idx_page_note_published (page_id, published)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE search_documents (
    id BIGINT NOT NULL AUTO_INCREMENT,
    doc_type VARCHAR(20) NOT NULL,
    ref_id BIGINT NOT NULL,
    title VARCHAR(300) NOT NULL,
    plain_text MEDIUMTEXT NOT NULL,
    href VARCHAR(500) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_search_doc (doc_type, ref_id),
    CONSTRAINT chk_search_doc_type CHECK (doc_type IN ('COURSE', 'MODULE', 'PAGE', 'KEYWORD')),
    FULLTEXT KEY ft_search_documents (title, plain_text)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
