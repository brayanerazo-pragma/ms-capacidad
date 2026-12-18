CREATE TABLE IF NOT EXISTS capacidades (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci NOT NULL,
    description VARCHAR(90) NOT NULL,
    CONSTRAINT uk_capacidades_name UNIQUE (name),
    CONSTRAINT capacidades_name_not_blank CHECK (length(trim(name)) > 0),
    CONSTRAINT capacidades_description_not_blank CHECK (length(trim(description)) > 0)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS capacidad_tecnologias (
    capacity_id BIGINT NOT NULL,
    technology_id BIGINT NOT NULL,
    PRIMARY KEY (capacity_id, technology_id),
    CONSTRAINT fk_capacidad FOREIGN KEY (capacity_id)
        REFERENCES capacidades(id) ON DELETE CASCADE
) ENGINE=InnoDB;
