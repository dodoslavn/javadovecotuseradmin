#!/bin/bash
source "$(dirname "$0")/../lib/common.sh"
skip_if_done

info "Installing apt-packaged Java libraries..."
DEBIAN_FRONTEND=noninteractive apt-get install -y -qq \
    libjakarta-servlet-api-java \
    libmariadb-java \
    libpostgresql-jdbc-java \
    libjbcrypt-java \
    librabbitmq-client-java \
    || error "Failed to install Java libraries"
# libpostgresql-jdbc-java is for the optional PostgreSQL backend; the MariaDB driver also serves
# MySQL (jdbc:mariadb://). Both drivers are bundled so the chosen DB system just works — see DbSystem.
# librabbitmq-client-java pulls in libslf4j-java as a system dependency.
log "Java libraries installed (servlet-api, mariadb-java, postgresql-jdbc, jbcrypt, rabbitmq-client, slf4j)"

complete_step
