FROM postgres:16-bookworm
RUN apt-get update && apt-get install -y --no-install-recommends pgbackrest && rm -rf /var/lib/apt/lists/*
COPY pgbackrest.conf /etc/pgbackrest/pgbackrest.conf
COPY maintenance.sh /usr/local/bin/maintenance
COPY role.sh /docker-entrypoint-initdb.d/role.sh
RUN chmod 755 /usr/local/bin/maintenance && mkdir -p /var/lib/pgbackrest && chown postgres:postgres /var/lib/pgbackrest
CMD ["postgres","-c","archive_mode=on","-c","archive_command=pgbackrest --stanza=relay archive-push %p","-c","archive_timeout=300"]
