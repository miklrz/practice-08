CREATE TABLE suppliers (
    id BIGINT PRIMARY KEY,
    name VARCHAR(150) NOT NULL
);
CREATE TABLE products (
    id BIGINT PRIMARY KEY,
    supplier_id BIGINT NOT NULL REFERENCES suppliers(id),
    name VARCHAR(150) NOT NULL,
    unit_price NUMERIC(12, 2) NOT NULL CHECK (unit_price > 0),
    available BOOLEAN NOT NULL
);
INSERT INTO suppliers VALUES (1, 'КанцОпт'), (2, 'ОфисМаркет');
INSERT INTO products VALUES (101, 1, 'Бумага А4', 345.00, true),
                            (102, 2, 'Блокнот А5', 79.50, true),
                            (103, 1, 'Набор маркеров', 185.50, false);
