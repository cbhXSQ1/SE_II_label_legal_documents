ALTER TABLE learning_record ADD COLUMN first_read_at DATETIME(6);
UPDATE learning_record SET first_read_at = read_at WHERE first_read_at IS NULL;
