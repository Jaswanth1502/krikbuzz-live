#!/bin/sh
# Starts the backend, waits until it is healthy, then opens the public port with nginx.
# Never print DATABASE_URL here: it contains the database password.
set -eu

# Neon gives one address: postgresql://user:password@host/db?sslmode=require. Spring needs it in three parts.
# "-pooler" is removed because Flyway needs a direct connection. The password must not contain % codes (Neon's do not).
if [ -n "${DATABASE_URL:-}" ]; then
  rest=${DATABASE_URL#*://}
  login=${rest%%@*}
  address=${rest#*@}
  address=${address%%\?*}
  export POSTGRES_USER="${login%%:*}"
  export POSTGRES_PASSWORD="${login#*:}"
  export DB_URL="jdbc:postgresql://$(echo "$address" | sed 's/-pooler\./\./')?sslmode=${DB_SSLMODE:-require}"
  unset DATABASE_URL
fi
if [ -n "${REDIS_URL:-}" ]; then
  export SPRING_DATA_REDIS_URL="$REDIS_URL"
fi
export CORS_ALLOWED_ORIGINS="${CORS_ALLOWED_ORIGINS:-${RENDER_EXTERNAL_URL:-http://localhost:${PORT:-10000}}}"
export PORT="${PORT:-10000}"

# The first request wakes the ML service on a free host, so it is ready when the first match needs it.
if [ -n "${ML_SERVICE_URL:-}" ]; then
  (wget -q -T 120 -O /dev/null "$ML_SERVICE_URL/health" || true) &
fi

# Sized for 512 MB. SERVER_PORT keeps the backend off the public port.
SERVER_PORT=8080 DB_POOL_SIZE="${DB_POOL_SIZE:-5}" "$JAVA_HOME/bin/java" \
  ${JAVA_OPTS:--Xmx200m -Xss512k -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=48m -XX:MaxMetaspaceSize=160m} \
  -jar /app/app.jar &
java_pid=$!
trap 'kill "$java_pid" 2>/dev/null || true' TERM INT

until wget -q -T 5 -O /dev/null http://127.0.0.1:8080/actuator/health 2>/dev/null; do
  kill -0 "$java_pid" 2>/dev/null || { echo "The backend stopped during startup. The reason is in the lines above."; exit 1; }
  sleep 2
done

envsubst '${PORT}' < /deploy/nginx.conf.template > /tmp/nginx.conf
nginx -c /tmp/nginx.conf
echo "Krikbuzz is ready"
wait "$java_pid"
