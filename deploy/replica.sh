#!/bin/sh
mysql --protocol=socket -uroot -p"$MYSQL_ROOT_PASSWORD" <<SQL
CREATE USER 'canal'@'%' IDENTIFIED WITH mysql_native_password BY '$CANAL_PASSWORD';
GRANT REPLICATION SLAVE, REPLICATION CLIENT ON *.* TO 'canal'@'%';
GRANT SELECT ON hub.* TO 'canal'@'%';
SQL
