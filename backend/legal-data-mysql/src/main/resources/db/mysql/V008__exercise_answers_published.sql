ALTER TABLE exercise ADD COLUMN answers_published BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE exercise_answer_item ADD COLUMN question_version INT NOT NULL DEFAULT 0;
