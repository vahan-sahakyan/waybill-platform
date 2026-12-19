#!/bin/sh
# one database and one owner per service, so no service can read another's tables
set -eu

for service in declarations tariff risk payments transit notices keycloak; do
	password=$(printenv "$(echo "$service" | tr a-z A-Z)_PASSWORD")
	psql -v ON_ERROR_STOP=1 -U postgres -v name="$service" -v password="$password" <<-'SQL'
		CREATE USER :"name" PASSWORD :'password';
		CREATE DATABASE :"name" OWNER :"name";
		REVOKE CONNECT ON DATABASE :"name" FROM PUBLIC;
	SQL
done
