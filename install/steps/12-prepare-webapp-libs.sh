#!/bin/bash
source "$(dirname "$0")/../lib/common.sh"
skip_if_done

info "Verifying compile-time Java libraries are installed (all from Debian apt)..."

[ -f /usr/share/java/jakarta-servlet-api.jar ] || error "jakarta-servlet-api.jar missing — did step 07 run?"
[ -f /usr/share/java/mariadb-java-client.jar ] || error "mariadb-java-client.jar missing — did step 07 run?"
[ -f /usr/share/java/jbcrypt.jar ]             || error "jbcrypt.jar missing — did step 07 run?"
[ -f /usr/share/java/amqp-client.jar ]         || error "amqp-client.jar missing — did step 07 run?"
[ -f /usr/share/java/slf4j-api.jar ]           || error "slf4j-api.jar missing — did step 07 run?"
# postgresql.jar is only needed for the optional PostgreSQL backend; warn, don't fail.
[ -f /usr/share/java/postgresql.jar ]          || info "postgresql.jar not present — PostgreSQL backend will be unavailable (fine for MariaDB/MySQL)."

log "All compile-time jars present in /usr/share/java/"
info "Runtime jars are loaded by Tomcat via PostResources (shared-libs), not bundled in the WAR."

complete_step
