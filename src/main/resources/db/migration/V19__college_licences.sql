-- College licences, seats, seat requests, enquiry college fields, COLLEGE_ADMIN wiring.

ALTER TABLE users
  ADD COLUMN college_id BIGINT NULL AFTER activated_at,
  ADD COLUMN roll_number VARCHAR(80) NULL AFTER college_id,
  ADD KEY idx_users_college (college_id);

ALTER TABLE enquiries
  ADD COLUMN designation VARCHAR(40) NULL AFTER role_label,
  ADD COLUMN designation_other VARCHAR(80) NULL AFTER designation,
  ADD COLUMN students_requested INT NULL AFTER learners,
  ADD COLUMN city VARCHAR(120) NULL AFTER organisation,
  ADD COLUMN state VARCHAR(120) NULL AFTER city;

CREATE TABLE colleges (
    id BIGINT NOT NULL AUTO_INCREMENT,
    name VARCHAR(200) NOT NULL,
    city VARCHAR(120) NOT NULL,
    state VARCHAR(120) NOT NULL,
    allowed_email_domains JSON NULL,
    status VARCHAR(20) NOT NULL,
    created_by BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    version INT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_college_status (status),
    CONSTRAINT fk_college_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT chk_college_status CHECK (status IN ('ACTIVE', 'SUSPENDED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

ALTER TABLE users
  ADD CONSTRAINT fk_users_college FOREIGN KEY (college_id) REFERENCES colleges (id);

CREATE TABLE licences (
    id BIGINT NOT NULL AUTO_INCREMENT,
    college_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    seats_total INT NOT NULL,
    starts_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    status VARCHAR(20) NOT NULL,
    enquiry_id BIGINT NULL,
    created_by BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    version INT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_licence_college (college_id),
    KEY idx_licence_course (course_id),
    KEY idx_licence_status (status),
    KEY idx_licence_expires (expires_at),
    CONSTRAINT fk_licence_college FOREIGN KEY (college_id) REFERENCES colleges (id),
    CONSTRAINT fk_licence_course FOREIGN KEY (course_id) REFERENCES courses (id),
    CONSTRAINT fk_licence_enquiry FOREIGN KEY (enquiry_id) REFERENCES enquiries (id),
    CONSTRAINT fk_licence_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT chk_licence_status CHECK (status IN ('ACTIVE', 'SUSPENDED', 'EXPIRED')),
    CONSTRAINT chk_licence_seats CHECK (seats_total >= 1 AND seats_total <= 10000)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE licence_seat_changes (
    id BIGINT NOT NULL AUTO_INCREMENT,
    licence_id BIGINT NOT NULL,
    old_seats INT NOT NULL,
    new_seats INT NOT NULL,
    reason VARCHAR(500) NOT NULL,
    changed_by BIGINT NULL,
    changed_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_seat_change_licence (licence_id),
    CONSTRAINT fk_seat_change_licence FOREIGN KEY (licence_id) REFERENCES licences (id),
    CONSTRAINT fk_seat_change_by FOREIGN KEY (changed_by) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE licence_seats (
    id BIGINT NOT NULL AUTO_INCREMENT,
    licence_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    assigned_at DATETIME(6) NOT NULL,
    assigned_by BIGINT NULL,
    released_at DATETIME(6) NULL,
    active_user_id BIGINT GENERATED ALWAYS AS (IF(released_at IS NULL, user_id, NULL)) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY uq_licence_active_user (licence_id, active_user_id),
    KEY idx_licence_seat_licence (licence_id),
    KEY idx_licence_seat_user (user_id),
    CONSTRAINT fk_licence_seat_licence FOREIGN KEY (licence_id) REFERENCES licences (id),
    CONSTRAINT fk_licence_seat_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_licence_seat_assigned_by FOREIGN KEY (assigned_by) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE seat_requests (
    id BIGINT NOT NULL AUTO_INCREMENT,
    college_id BIGINT NOT NULL,
    licence_id BIGINT NOT NULL,
    extra_seats INT NOT NULL,
    message VARCHAR(1000) NULL,
    status VARCHAR(20) NOT NULL,
    decided_by BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_seat_request_college (college_id),
    KEY idx_seat_request_licence (licence_id),
    KEY idx_seat_request_status (status),
    CONSTRAINT fk_seat_request_college FOREIGN KEY (college_id) REFERENCES colleges (id),
    CONSTRAINT fk_seat_request_licence FOREIGN KEY (licence_id) REFERENCES licences (id),
    CONSTRAINT fk_seat_request_decided_by FOREIGN KEY (decided_by) REFERENCES users (id),
    CONSTRAINT chk_seat_request_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    CONSTRAINT chk_seat_request_extra CHECK (extra_seats >= 1 AND extra_seats <= 10000)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

ALTER TABLE course_access
  ADD COLUMN licence_id BIGINT NULL AFTER source,
  ADD KEY idx_access_licence (licence_id),
  ADD CONSTRAINT fk_access_licence FOREIGN KEY (licence_id) REFERENCES licences (id);

INSERT INTO roles (name)
SELECT 'COLLEGE_ADMIN'
WHERE NOT EXISTS (SELECT 1 FROM roles WHERE name = 'COLLEGE_ADMIN');
