# casmon

A Compose Multiplatform desktop application for live monitoring of Apache Cassandra clusters. Connects over CQL, JMX, and Loki to give operators a real-time view of node health, compaction activity, latency, memory, and log events — all in a single window.

---

## Features

| View | What it shows |
|------|---------------|
| **Overview** | Node health grid (heap %, compaction count, read p99), cluster summary tiles (pending compactions, worst latencies, SSTable count), active compaction list, token ring ownership chart |
| **Compaction** | Live compaction tasks with progress bars and SSTable visualization; recent compaction history table |
| **Table Health** | Per-table SSTable count sparkline, tombstone p99/max, read amplification, bloom filter FPR, compression ratio, average partition size — with amber/red threshold coloring |
| **Latency** | Per-table read and write sparklines for p50 / p99 / p999; amber card border when p99 > 20 ms |
| **Memory & GC** | Per-node heap progress bar (red > 75 %), CommitLog pending tasks and size, memtable bar chart with Loki flush markers, GC pause timeline |
| **Event Feed** | Loki log stream with level/category filter chips (All / ERROR / WARN / Tombstone / Flush / Schema), node dropdown, and hover-pause auto-scroll |
| **Settings** | Add/remove nodes, edit polling intervals and Loki URL, live connection test (CQL + JMX) per node, save-and-hot-reload pollers without restarting the app |

### Navigation

Press `1`–`6` to jump between views, `S` to open Settings. Click a node name in the sidebar to focus on a single node; click **Cluster** to return to the aggregate view.

---

## Requirements

| Tool | Minimum version |
|------|----------------|
| JDK | 21+ (toolchain configured for 21; tested with Java 25) |
| Docker Desktop | 4.x with ≥ 4 GB VM memory (for the bundled three-node cluster) |
| OS | macOS or Linux with a desktop display (Compose Desktop does not support headless) |

---

## Quick start

```bash
# 1. Start the local three-node Cassandra + Loki + Promtail stack
make up

# 2. Wait until all three nodes have joined the ring (~3–5 min on first boot)
make wait-ready

# 3. Launch the app — it reads default.properties and connects automatically
make run
```

casmon starts polling immediately. Nodes that have not yet responded show as **DEGRADED**; once data arrives they transition to **CONNECTED**. The window title updates to `casmon — X/Y nodes` as nodes come online.

---

## Configuration

On first run casmon loads the bundled `default.properties` (no file is written automatically). To persist custom settings, open the **Settings** view and press **Save**, or create `~/.config/casmon/casmon.properties` manually. The app hot-reloads pollers when you save — no restart needed.

### Default config (matches the bundled docker-compose)

```properties
nodes.count=3

nodes.0.id=cassandra-1
nodes.0.host=127.0.0.1
nodes.0.cqlPort=9042
nodes.0.jmxPort=7199

nodes.1.id=cassandra-2
nodes.1.host=127.0.0.1
nodes.1.cqlPort=9043
nodes.1.jmxPort=7200

nodes.2.id=cassandra-3
nodes.2.host=127.0.0.1
nodes.2.cqlPort=9044
nodes.2.jmxPort=7201

polling.cqlInterval=30
polling.jmxInterval=10

loki.url=http://127.0.0.1:3100
loki.nodeLabel=nodeLabel
```

### JMX authentication

casmon reads JMX credentials from system properties `casmon.jmx.username` and `casmon.jmx.password` (pass via `-D` flags in the launch script, or configure them in the Settings view). The bundled docker-compose disables JMX auth entirely via `JVM_EXTRA_OPTS: "-Dcom.sun.management.jmxremote.authenticate=false"`, so no credentials are needed for local development.

---

## Bundled cluster (docker-compose)

The `docker-compose.yaml` at the repo root starts a ready-to-use three-node Cassandra cluster plus a Loki log aggregation stack:

| Container | Role | CQL port | JMX port |
|-----------|------|----------|----------|
| `cassandra-1` | Seed node | 9042 | 7199 |
| `cassandra-2` | Peer | 9043 | 7200 |
| `cassandra-3` | Peer | 9044 | 7201 |
| `loki` | Log aggregator | 3100 | — |
| `promtail` | Log shipper — reads Docker container stdout and labels it by container name | — | — |

```bash
make up                # start the cluster in the background
make wait-ready        # block until all three nodes are Up/Normal (nodetool UN)
make ps                # check container status
make logs              # tail all container logs
make logs-loki         # tail Loki logs only
make logs-promtail     # tail Promtail logs only
make nodetool-status   # run nodetool status on cassandra-1
make cqlsh-1           # open a cqlsh session on cassandra-1
make query-loki        # query Loki for the last 5 min of Cassandra logs
make down              # stop and remove containers (data volumes are preserved)
make clean             # stop + remove containers AND volumes (full reset)
```

**Memory:** Each node is capped at 1 GB (`mem_limit: 1g`). Docker Desktop needs at least **4 GB** of VM memory (Preferences → Resources → Memory).

**First boot:** `cassandra-2` waits for `cassandra-1` to be healthy before starting, and `cassandra-3` waits for `cassandra-2`. Full ring formation takes 3–5 minutes. `make wait-ready` polls `nodetool status` and exits only when all three nodes are `UN`.

---

## Development

```bash
make build        # compile Kotlin sources only
make test         # run all unit tests (81 tests, no cluster required)
make test-live    # unit tests + live JMX/Loki smoke tests (requires make up && make wait-ready)
make package      # build a distributable AppImage via jpackage
```

### Architecture overview

```
Main.kt
 └─ application { Window(title = reactive) }
     ├─ ConfigLoader        — loads/saves ~/.config/casmon/casmon.properties
     ├─ CasmonState         — SnapshotStateMap<nodeId, ArrayDeque<MetricsUpdate(cap=60)>>
     ├─ NodePollerSet × N   — CQL + JMX coroutine polling loops per node, with exponential backoff
     ├─ LokiPoller          — single Ktor HTTP loop, deduplicates events across polls
     └─ App (Composable)
         ├─ Sidebar          — node selector, view navigation, heap progress bar, cluster health dot
         └─ MainContent      — routes to the active view composable (Overview … Settings)
```

Each poll cycle appends a `MetricsUpdate(nodeId, source, timestamp, data: NodeMetrics)` to the node's ring buffer (capacity 60, roughly 10 minutes at the default 10 s JMX interval). Views read from this buffer directly. All aggregation helpers accept `Map<String, ArrayDeque<MetricsUpdate>>` so they are testable without a Compose runtime.

### Data sources

| Source | Default interval | What it populates in `NodeMetrics` |
|--------|-----------------|-------------------------------------|
| **CQL** | 30 s | Active compactions, compaction history, thread pool pending/active counts |
| **JMX** | 10 s | Per-table latency histograms (p50/p99/p999), SSTable counts, tombstone stats, memtable bytes, disk bytes, bloom filter FPR, read amplification, heap and GC stats, token ownership, gossip state, CommitLog metrics |
| **Loki** | 5 s | `LogEvent` list per node — tombstone WARN, memtable flush INFO, schema INFO, ERROR-level events |

### Running against your own cluster

1. Edit `~/.config/casmon/casmon.properties` (or use the Settings view) and set each node's `host`, `cqlPort`, and `jmxPort`.
2. If JMX auth is enabled, set `casmon.jmx.username` and `casmon.jmx.password`.
3. Point `loki.url` at your Loki instance and set `loki.nodeLabel` to the label key promtail uses for container/host names.

---

## License

MIT
