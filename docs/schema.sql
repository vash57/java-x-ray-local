-- Java X-Ray Local: database schema (MySQL 8).
-- For reference only. The application creates these tables itself on first start
-- (Hibernate, spring.jpa.hibernate.ddl-auto=update), so you do not need to run this file.

CREATE DATABASE IF NOT EXISTS javaxray;
USE javaxray;

-- A program the user chose to keep (Save button). Entity: SavedProgram.
CREATE TABLE IF NOT EXISTS saved_program (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    title      VARCHAR(120) NOT NULL,
    source     TEXT         NOT NULL,          -- the Java source code
    updated_at DATETIME(6)  NOT NULL,
    PRIMARY KEY (id)
);

-- One row for every run (Run and visualise). Entity: ExecutionRecord.
CREATE TABLE IF NOT EXISTS execution_record (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    title          VARCHAR(120) NOT NULL,
    source         TEXT         NOT NULL,      -- the code as it was run, so the run can be repeated
    status         VARCHAR(20)  NOT NULL,      -- OK, COMPILE_ERROR, RUNTIME_ERROR or LIMIT_REACHED
    step_count     INT          NOT NULL,      -- number of recorded execution steps
    duration_ms    BIGINT       NOT NULL,      -- compile + trace time
    output_preview VARCHAR(500) NOT NULL,      -- first part of the console output
    ran_at         DATETIME(6)  NOT NULL,
    quiz_right     INT          NULL,          -- quiz mode: correct answers (NULL if no question answered)
    quiz_asked     INT          NULL,          -- quiz mode: questions answered
    PRIMARY KEY (id)
);

-- Queries that are handy when demonstrating the project:
-- SELECT id, title, updated_at FROM saved_program ORDER BY updated_at DESC;
-- SELECT id, title, status, step_count, duration_ms, quiz_right, quiz_asked, ran_at
--   FROM execution_record ORDER BY ran_at DESC LIMIT 10;
-- SELECT status, COUNT(*) AS runs, AVG(step_count) AS avg_steps FROM execution_record GROUP BY status;
