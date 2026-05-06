COMPOSE ?= docker compose
COMPOSE_FILE ?= docker-compose.yaml
LOKI_URL ?= http://localhost:3100
LOKI_QUERY ?= {nodeLabel=~\"cassandra-[1-3]\"}
LOKI_SINCE_MIN ?= 5

GRADLEW ?= ./gradlew
JMX_HOSTS ?= 127.0.0.1,127.0.0.1,127.0.0.1
JMX_PORTS ?= 7199,7200,7201
# JMX auth is disabled via JVM_EXTRA_OPTS in docker-compose.yaml — no credentials needed
LOKI_TEST_URL ?= http://127.0.0.1:3100

.PHONY: run build test test-live package \
        up down restart ps logs clean wait-ready \
        cqlsh-1 cqlsh-2 cqlsh-3 nodetool-status logs-loki logs-promtail query-loki

## App targets

# Launch the casmon desktop app (cluster optional — app degrades gracefully without it)
run:
	$(GRADLEW) app:run

# Compile sources without launching
build:
	$(GRADLEW) app:compileKotlin

# Run all unit tests (no cluster required; live tests are skipped)
test:
	$(GRADLEW) app:test --no-daemon

# Run all tests including live JMX + Loki smoke tests (requires: make up && make wait-ready first)
test-live:
	$(GRADLEW) app:test --no-daemon \
	  -PcasmonLiveJmx=true -PcasmonLiveJmxStrict=true \
	  -PcasmonLiveJmxHosts=$(JMX_HOSTS) \
	  -PcasmonLiveJmxPorts=$(JMX_PORTS) \
	  -PcasmonLiveLoki=true -PcasmonLiveLokiStrict=true \
	  -PcasmonLiveLokiUrl=$(LOKI_TEST_URL)

# Build a distributable Linux AppImage (output: app/build/dist/casmon/)
package:
	$(GRADLEW) app:packageAppImage

## Cluster targets

up:
	$(COMPOSE) -f $(COMPOSE_FILE) up -d

down:
	$(COMPOSE) -f $(COMPOSE_FILE) down

restart: down up

ps:
	$(COMPOSE) -f $(COMPOSE_FILE) ps

logs:
	$(COMPOSE) -f $(COMPOSE_FILE) logs -f --tail=200

logs-loki:
	$(COMPOSE) -f $(COMPOSE_FILE) logs -f --tail=200 loki

logs-promtail:
	$(COMPOSE) -f $(COMPOSE_FILE) logs -f --tail=200 promtail

query-loki:
	@start_ns=$$(date -u -v-$(LOKI_SINCE_MIN)M +%s)000000000; \
	end_ns=$$(date -u +%s)000000000; \
	curl -sG "$(LOKI_URL)/loki/api/v1/query_range" \
	  --data-urlencode "query=$(LOKI_QUERY)" \
	  --data-urlencode "start=$$start_ns" \
	  --data-urlencode "end=$$end_ns" \
	  --data-urlencode "limit=200"

clean:
	$(COMPOSE) -f $(COMPOSE_FILE) down -v --remove-orphans

wait-ready:
	@echo "Waiting for all Cassandra nodes to be Up/Normal (UN)..."
	@until $(COMPOSE) -f $(COMPOSE_FILE) exec -T cassandra-1 nodetool status 2>/dev/null | grep -q 'UN[[:space:]]\+cassandra-1'; do sleep 5; done
	@until $(COMPOSE) -f $(COMPOSE_FILE) exec -T cassandra-1 nodetool status 2>/dev/null | grep -q 'UN[[:space:]]\+cassandra-2'; do sleep 5; done
	@until $(COMPOSE) -f $(COMPOSE_FILE) exec -T cassandra-1 nodetool status 2>/dev/null | grep -q 'UN[[:space:]]\+cassandra-3'; do sleep 5; done
	@echo "All nodes are UN."

cqlsh-1:
	$(COMPOSE) -f $(COMPOSE_FILE) exec cassandra-1 cqlsh

cqlsh-2:
	$(COMPOSE) -f $(COMPOSE_FILE) exec cassandra-2 cqlsh

cqlsh-3:
	$(COMPOSE) -f $(COMPOSE_FILE) exec cassandra-3 cqlsh

nodetool-status:
	$(COMPOSE) -f $(COMPOSE_FILE) exec cassandra-1 nodetool status
