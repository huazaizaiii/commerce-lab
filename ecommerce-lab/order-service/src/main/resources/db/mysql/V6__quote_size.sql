-- A 50-line multilingual quote with image URLs can exceed the 64 KiB TEXT limit.
ALTER TABLE checkout_quote MODIFY COLUMN snapshot MEDIUMTEXT NOT NULL;
