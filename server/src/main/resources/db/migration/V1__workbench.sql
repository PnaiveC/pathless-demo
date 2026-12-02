CREATE TABLE workbench_record (
    kind text NOT NULL,
    id text NOT NULL,
    body jsonb NOT NULL,
    PRIMARY KEY (kind, id)
);
INSERT INTO workbench_record VALUES ('system', 'write-lock', '{}');
