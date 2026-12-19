-- one database and one owner per service, so no service can read another's tables
CREATE USER declarations PASSWORD 'declarations';
CREATE DATABASE declarations OWNER declarations;
REVOKE CONNECT ON DATABASE declarations FROM PUBLIC;

CREATE USER tariff PASSWORD 'tariff';
CREATE DATABASE tariff OWNER tariff;
REVOKE CONNECT ON DATABASE tariff FROM PUBLIC;
