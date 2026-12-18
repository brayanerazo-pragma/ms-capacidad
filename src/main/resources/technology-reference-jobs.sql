CREATE TABLE IF NOT EXISTS technology_reference_jobs (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    capacity_id BIGINT NULL,
    cleanup_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    technology_ids VARCHAR(2200) NOT NULL,
    state VARCHAR(24) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_attempt_at TIMESTAMP NULL,
    UNIQUE KEY uk_reference_capacity (capacity_id),
    KEY ix_reference_state (state, created_at)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS capacity_deletion_operations (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    capacity_ids VARCHAR(2200) NOT NULL,
    state VARCHAR(16) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS capacity_deletion_results (
    operation_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    capacity_id BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL,
    cleanup_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    PRIMARY KEY (operation_id, capacity_id),
    UNIQUE KEY uk_capacity_deletion_cleanup (cleanup_id),
    CONSTRAINT fk_capacity_deletion_operation FOREIGN KEY (operation_id)
        REFERENCES capacity_deletion_operations(id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- Run only during the initial maintenance window, with all association writers paused.
INSERT INTO technology_reference_jobs (id, capacity_id, technology_ids, state)
SELECT UUID(), c.id, GROUP_CONCAT(ct.technology_id ORDER BY ct.technology_id SEPARATOR ','), 'BOOTSTRAP'
FROM capacidades c
JOIN capacidad_tecnologias ct ON ct.capacity_id = c.id
LEFT JOIN technology_reference_jobs j ON j.capacity_id = c.id
WHERE j.id IS NULL
GROUP BY c.id;
