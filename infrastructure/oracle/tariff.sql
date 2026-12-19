-- the government's old tariff table: text everywhere, and nothing checks it
ALTER SESSION SET CONTAINER = FREEPDB1;

CREATE TABLE customs.tariff_rates (
    id NUMBER(19) PRIMARY KEY,
    hs_code CHAR(10),
    origin CHAR(2),
    rate VARCHAR2(8),
    valid_from DATE NOT NULL
);
