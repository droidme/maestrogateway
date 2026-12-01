# MaestroGateway (Java)

[![Java 21](https://img.shields.io/badge/Java-21%20LTS-ED8B00?logo=openjdk&logoColor=white)](https://adoptium.net/)
[![Spring Boot 4.1](https://img.shields.io/badge/Spring%20Boot-4.1-6DB33F?logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![Apache Camel 4.23](https://img.shields.io/badge/Apache%20Camel-4.23-F69923?logo=apache&logoColor=white)](https://camel.apache.org/)
[![MQTT 5](https://img.shields.io/badge/MQTT-5.0-660066?logo=eclipse-mosquitto&logoColor=white)](https://mqtt.org/)
[![Docker Hub](https://img.shields.io/badge/Docker-droidme%2Fmaestrogateway-2496ED?logo=docker&logoColor=white)](https://hub.docker.com/r/droidme/maestrogateway)
[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-blue.svg)](LICENSE)

A Spring Boot + Apache Camel gateway for **MCZ pellet stoves with Maestro technology**.

It speaks the stove's local WebSocket protocol and exposes the stove to Home Assistant,
openHAB or any other MQTT-capable home automation system. It is a Java port of the Python
[Chibald/maestrogateway](https://github.com/Chibald/maestrogateway) project, with a JSON-only MQTT
interface plus Home Assistant discovery, health endpoints and metrics.

[What it does](#what-it-does) · [Quick start](#quick-start) · [Configuration](#configuration) · [MQTT interface](#mqtt-interface) · [Home Assistant](#home-assistant-discovery) · [Health & metrics](#health-and-metrics) · [Troubleshooting](#troubleshooting)

> [!WARNING]
> The protocol is reverse engineered. Use at your own risk. See the original disclaimer: this
> software comes with no warranty, and controlling a combustion appliance is inherently risky.

---

## What it does

```mermaid
flowchart LR
    Stove(["MCZ Maestro Stove"])

    subgraph GW["MaestroGateway (Spring Boot + Apache Camel)"]
        direction TB
        WS["MaestroWebSocketClient (JDK HttpClient + Watchdog)"]

        subgraph IN["Inbound: stove-frame"]
            direction LR
            Parse["FrameProcessor"] --> Diff["ChangeFilterProcessor"] --> PubProc["InfoPublishProcessor"]
        end

        subgraph OUT["Outbound: mqtt-command"]
            direction LR
            Ingest["CommandIngestProcessor"] --> Queue[("CommandQueue")] --> Encode["CommandEncoder"]
        end

        Poll["stove-poll (15 s timer)"]
        HA["HomeAssistantDiscovery"]
        Pub["MqttPublisher (Paho MQTT 5)"]
        Act["Actuator (/actuator/health & /metrics)"]

        WS -->|"info & extra frames"| Parse
        PubProc --> Pub
        Poll -->|"GetInfo"| Queue
        Poll -->|"heartbeat"| Pub
        HA -->|"retained configs"| Pub
        Encode -->|"stove commands"| WS
    end

    Broker[("MQTT 5 Broker")]
    Clients(["Home Assistant / openHAB"])

    Stove <-->|"WebSocket :81"| WS
    Pub -->|"Maestro, Maestro/state, homeassistant/..."| Broker
    Broker -->|"Maestro/Command"| Ingest
    Broker <-->|"MQTT 5"| Clients
```

* Connects to the stove's access point (`192.168.120.1:81` by default).
* Polls `C|RecuperoInfo` every 15 seconds and parses the pipe-separated hexadecimal frame.
* Publishes only **changed** values as one JSON document, so MQTT is not flooded.
* Accepts JSON commands on `Maestro/Command` and translates them to
  `C|WriteParametri|…` / `C|Diagnostica|…` / `C|SalvaDataOra|…`.
* Reconnects automatically, with an optional `disconnected` status after a configurable number of
  failed attempts.
* Optionally publishes **Home Assistant MQTT discovery** (sensors, switches, numbers, selects, buttons).
* Exposes Spring Boot Actuator **health** and **Micrometer metrics**.

---

## Requirements

| Component | Version |
|---|---|
| Java | 21 (LTS) |
| Spring Boot | 4.1.x |
| Apache Camel | 4.23.x |
| MQTT broker | **MQTT 5** capable (Mosquitto 2.x, EMQX, HiveMQ, HA Mosquitto add-on) |
| Stove network | a host with Wi-Fi connected to the stove's AP and a second interface to your LAN |

The gateway uses Camel's `paho-mqtt5` component. If you must keep an MQTT 3.1.1-only broker,
the Python gateway (or a broker upgrade) is the safer choice.

---

## Quick start

### Local (Maven)

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
mvn spring-boot:run \
  -Dspring-boot.run.arguments="--maestro.mqtt.broker-url=tcp://192.168.1.10:1883 \
                               --maestro.stove.host=192.168.120.1"
```

Or build a jar:

```bash
mvn clean package
java -jar target/maestrogateway-1.1.2.jar \
  --maestro.mqtt.broker-url=tcp://192.168.1.10:1883
```

Configuration can also be supplied entirely through environment variables:

```bash
MAESTRO_MQTT_BROKER_URL=tcp://192.168.1.10:1883 \
MAESTRO_STOVE_HOST=192.168.120.1 \
java -jar target/maestrogateway-1.1.2.jar
```

### Docker & Raspberry Pi

Prebuilt multi-arch images (`linux/amd64` and `linux/arm64` for Raspberry Pi) are available on Docker Hub:
[`droidme/maestrogateway:latest`](https://hub.docker.com/r/droidme/maestrogateway) (or pinned release `droidme/maestrogateway:1.1.2`).

#### Network Requirements (Raspberry Pi / Linux)

The MCZ stove typically acts as its own Wi-Fi access point (`192.168.120.1:81`), so the gateway host bridges two networks:

```mermaid
flowchart LR
    subgraph StoveNet["Stove Wi-Fi AP (192.168.120.0/24)"]
        Stove["MCZ Stove (192.168.120.1:81)"]
    end

    subgraph Pi["Raspberry Pi / Linux Host (Docker network_mode: host)"]
        WLAN["wlan0 (Wi-Fi)"]
        App["MaestroGateway (:8080 Actuator)"]
        ETH["eth0 (Ethernet)"]
        WLAN <--> App <--> ETH
    end

    subgraph LAN["Home LAN (e.g. 192.168.1.0/24)"]
        Broker["MQTT 5 Broker (:1883)"]
        HA["Home Assistant / openHAB"]
        Broker <--> HA
    end

    Stove <-->|"WebSocket"| WLAN
    ETH <-->|"MQTT 5"| Broker
```

* Connect the Pi's Wi-Fi (`wlan0`) to the stove's access point.
* Connect the Pi's Ethernet (`eth0`) to your local network (where your MQTT broker or Home Assistant runs).
* `network_mode: host` (or `--net=host`) is **required** on Linux so the container directly uses the host interfaces to reach `192.168.120.1`.

> [!NOTE]
> On macOS and Windows, Docker host networking has limitations — use a Linux VM or run the standalone jar directly.

#### Option A: Docker Compose (Recommended)

1. Clone or copy `docker-compose.yml` and `.env.example`:
   ```bash
   cp .env.example .env
   ```
2. Edit `.env` to set your MQTT broker address and credentials:
   ```dotenv
   MAESTRO_MQTT_BROKER_URL=tcp://192.168.1.10:1883
   MAESTRO_STOVE_HOST=192.168.120.1
   ```
3. Start the container:
   ```bash
   docker compose up -d
   docker compose logs -f maestrogateway
   ```

#### Option B: Standalone `docker run`

```bash
docker run -d \
  --name maestrogateway \
  --restart unless-stopped \
  --net=host \
  -e MAESTRO_MQTT_BROKER_URL="tcp://192.168.1.10:1883" \
  -e MAESTRO_STOVE_HOST="192.168.120.1" \
  -e MAESTRO_HOME_ASSISTANT_ENABLED="true" \
  -e TZ="Europe/Berlin" \
  droidme/maestrogateway:1.1.2
```

#### Option C: Build image locally with Jib

To build the image locally into your local Docker daemon:
```bash
mvn compile jib:dockerBuild
```

---

## Configuration

All properties live under `maestro.*` and can be overridden with environment variables
(relaxed binding: `maestro.mqtt.broker-url` → `MAESTRO_MQTT_BROKER_URL`).

### MQTT

| Property | Env var | Default | Description |
|---|---|---|---|
| `maestro.mqtt.enabled` | `MAESTRO_MQTT_ENABLED` | `true` | Disable MQTT entirely (offline development/tests) |
| `maestro.mqtt.broker-url` | `MAESTRO_MQTT_BROKER_URL` | `tcp://localhost:1883` | Broker URL |
| `maestro.mqtt.client-id` | `MAESTRO_MQTT_CLIENT_ID` | `mcz-stove` | Base client id (`-sub`/`-pub` are appended) |
| `maestro.mqtt.username` | `MAESTRO_MQTT_USERNAME` | – | Broker username |
| `maestro.mqtt.password` | `MAESTRO_MQTT_PASSWORD` | – | Broker password |
| `maestro.mqtt.publish-prefix` | `MAESTRO_MQTT_PUBLISH_PREFIX` | `Maestro` | JSON state and status topic |
| `maestro.mqtt.command-prefix` | `MAESTRO_MQTT_COMMAND_PREFIX` | `Maestro/Command` | JSON command topic |
| `maestro.mqtt.qos` | `MAESTRO_MQTT_QOS` | `1` | QoS for publish and subscribe |
| `maestro.mqtt.start-retry-interval-ms` | `MAESTRO_MQTT_START_RETRY_INTERVAL_MS` | `10000` | Retry interval while the broker is unreachable at startup |

### Stove

| Property | Env var | Default | Description |
|---|---|---|---|
| `maestro.stove.auto-connect` | `MAESTRO_STOVE_AUTO_CONNECT` | `true` | Connect when the application is ready |
| `maestro.stove.host` | `MAESTRO_STOVE_HOST` | `192.168.120.1` | Stove IP address |
| `maestro.stove.port` | `MAESTRO_STOVE_PORT` | `81` | Stove WebSocket port |
| `maestro.stove.path` | `MAESTRO_STOVE_PATH` | `/` | WebSocket path |
| `maestro.stove.connect-timeout` | `MAESTRO_STOVE_CONNECT_TIMEOUT` | `10s` | Connection timeout |
| `maestro.stove.poll-interval-ms` | `MAESTRO_STOVE_POLL_INTERVAL_MS` | `15000` | Information poll interval |
| `maestro.stove.ping-interval-ms` | `MAESTRO_STOVE_PING_INTERVAL_MS` | `0` | WebSocket ping interval (`0` disables client pings; stove sends its own pings and `arduino-WebSocketsServer` replies with masked PONGs) |
| `maestro.stove.read-timeout-ms` | `MAESTRO_STOVE_READ_TIMEOUT_MS` | `45000` | Reconnect when no frame arrived for this long |
| `maestro.stove.reconnect-delay-ms` | `MAESTRO_STOVE_RECONNECT_DELAY_MS` | `2000` | Delay between reconnect attempts |
| `maestro.stove.alert-after-failed-reconnects` | `MAESTRO_STOVE_ALERT_AFTER_FAILED_RECONNECTS` | `5` | Failed attempts before `disconnected` is published |

### Home Assistant / health

| Property | Default | Description |
|---|---|---|
| `maestro.home-assistant.enabled` | `true` | Publish MQTT discovery documents |
| `maestro.home-assistant.discovery-prefix` | `homeassistant` | HA discovery prefix |
| `maestro.home-assistant.device-id` | `mcz_stove` | Device identifier used in discovery topics |
| `maestro.home-assistant.device-name` | `MCZ Stove` | Display name |
| `maestro.home-assistant.manufacturer` / `.model` | `MCZ` / `Maestro pellet stove` | Device metadata |
| `maestro.home-assistant.refresh-interval-ms` | `3600000` | Republish retained discovery documents (survives broker restarts losing retained state) |
| `maestro.health.fail-on-stove-disconnect` | `false` | Report health `DOWN` when the stove is not connected |
| `maestro.health.stale-after` | `60s` | Mark the stove stale after this much silence |

---

## MQTT interface

```mermaid
sequenceDiagram
    autonumber
    participant HA as Home Assistant / Client
    participant MQTT as MQTT 5 Broker
    participant GW as MaestroGateway
    participant Stove as MCZ Stove

    rect rgba(128, 128, 128, 0.08)
        Note over MQTT,Stove: Periodic poll (every 15 s)
        GW->>Stove: C|RecuperoInfo
        Stove-->>GW: 01|0B|...|2F (pipe-separated hex frame)
        GW->>GW: Parse fields & diff against ChangeDetector
        GW->>MQTT: Publish changed JSON fields to Maestro
        GW->>MQTT: Publish ON heartbeat to Maestro/state
    end

    rect rgba(128, 128, 128, 0.08)
        Note over HA,Stove: Command execution
        HA->>MQTT: Publish {"Command":"Temperature_Setpoint","Value":20.5} to Maestro/Command
        MQTT->>GW: Deliver on mqtt-command route
        GW->>GW: Deduplicate in CommandQueue & encode on send
        GW->>Stove: C|WriteParametri|42|41
    end
```

### Published state

All changed values are published as one JSON object on `Maestro`:

```json
{"Stove_State":11,"Power":1,"Ambient_Temperature":23.5,"Fume_Temperature":155}
```

Connection status is published as `{"Status":"connected"}` / `{"Status":"disconnected"}` on the same
topic. `Maestro/state = ON` is published every poll while connected as a heartbeat on its own topic.

The full field list matches the Python gateway (61 information fields). Only changed values are
published. Unknown/new firmware fields are published as `Unknown<n>`. Note that
`WifiSondeTemperature1`…`3` remain raw half-degree integers for Python gateway compatibility (e.g.
`43` = `21.5 °C`, `254` = disconnected/timeout, `255` = absent). In addition, `Room_Input` (`0` = thermostat, `1` = stove probe,
`255` = WiFi probe) is read from `C|RecuperoParametriExtra|11`, and `WifiSondeInterval1`…`3`
report the expected interval in minutes returned by the stove after a virtual probe update.

### Commands

Publish JSON to `Maestro/Command`:

```bash
mosquitto_pub -t 'Maestro/Command' -m '{"Command":"Power","Value":1}'                  # on
mosquitto_pub -t 'Maestro/Command' -m '{"Command":"Power","Value":0}'                  # off
mosquitto_pub -t 'Maestro/Command' -m '{"Command":"Temperature_Setpoint","Value":20.5}'
mosquitto_pub -t 'Maestro/Command' -m '{"Command":"Power_Level","Value":3}'
mosquitto_pub -t 'Maestro/Command' -m '{"Command":"Eco_Mode","Value":1}'
mosquitto_pub -t 'Maestro/Command' -m '{"Command":"Refresh","Value":1}'                # clear change cache
mosquitto_pub -t 'Maestro/Command' -m '{"Command":"GetInfo","Value":1}'                # poll immediately
mosquitto_pub -t 'Maestro/Command' -m '{"Command":"Set_DateTime","Value":"NOW"}'       # sync stove clock
mosquitto_pub -t 'Maestro/Command' -m '{"Command":"WifiSonde_Temperature1","Value":21.5}'  # virtual WiFi probe
```

Supported command names:

| Group | Commands |
|---|---|
| Basic | `Power`, `Power_Level`, `Temperature_Setpoint`, `Boiler_Setpoint`, `Fan_State`, `DuctedFan1`, `DuctedFan2`, `Eco_Mode`, `Silent_Mode`, `Active_Mode`, `Control_Mode`, `Chronostat`, `Chronostat_T1`…`T3`, `Profile`, `Sleep`, `Summer_Mode`, `Pellet_Sensor`, `Adaptive_Mode`, `AntiFreeze`, `Sound_Effects`, `Celsius_Fahrenheit`, `Feeding_Screw`, `Reset_Alarm`, `Reset_Active`, `WifiSonde_Temperature1`…`3`, `Room_Input` |
| Diagnostics | `Diagnostics`, `RPM_Fam_Fume`, `RPM_WormWheel`, `Active`, `Ignitor`, `FrontFan`, `Pump_PWM`, `3wayvalve`, `Diagnostics_DuctedFan1`, `Diagnostics_DuctedFan2` |
| Date/time | `Set_DateTime` (`NOW` or `ddMMyyyyHHmm`) |
| Daemon | `Refresh`, `GetInfo`, `GetExtraParameters` |

Diagnostics commands only work while the stove is **off** and in diagnostics mode. `Reset_Alarm`
and `Reset_Active` expect `255`.

### Virtual WiFi room probe (Home Assistant sensor)

`WifiSonde_Temperature1`…`3` allow feeding an external temperature (for example from any Home
Assistant sensor) to the stove instead of the physical MCZ WiFi probe (`C|RecuperaTemperaturaWiFi|51…53|<T*2>|1.3.1|00|80`,
rounded to half degrees, accepted range `0`–`100 °C`).

```mermaid
sequenceDiagram
    participant HA as Home Assistant
    participant GW as MaestroGateway
    participant Stove as MCZ Stove

    Note over GW,Stove: On connect (and after Room_Input write)
    GW->>Stove: C|RecuperoParametriExtra|11
    Stove-->>GW: 03|... (Room_Input = 255 = WiFi probe)

    Note over HA,Stove: Periodic room temperature update (every 10 min)
    HA->>GW: Maestro/Command {"Command":"WifiSonde_Temperature1","Value":21.5}
    alt Room_Input is 255 (or unknown)
        GW->>Stove: C|RecuperaTemperaturaWiFi|51|43|1.3.1|00|80
        Stove-->>GW: 0f (expected interval: 15 min)
        GW-->>HA: Maestro {"WifiSondeInterval1":15}
    else Room_Input is 0 (thermostat) or 1 (stove probe)
        GW->>GW: Skip with warning (protects internal probe)
    end
```

* **Room input guard:** Enable the WiFi probe as the room temperature source on the stove first
  (in the MCZ app, via the Home Assistant `Room input` config select, or `{"Command":"Room_Input","Value":255}`),
  so `Room_Input` reports `255`. If `Room_Input` is known and not `255`, the gateway skips
  `WifiSonde_Temperature*` with a warning to avoid overwriting the stove's own internal probe reading.
* **Keep updates periodic:** The stove replies with the expected interval in minutes (usually `15`,
  published as `WifiSondeInterval1`). If updates stop arriving, the stove falls back to manual mode
  and marks the probe disconnected.
* **Do not send unavailable values:** Only publish when your source sensor provides a valid number.

> [!IMPORTANT]
> `Room_Input` writes to the stove's permanent memory (`C|WriteBancaDati|356|1|ff`). Only change it
> manually — never from a periodic automation.

Example Home Assistant automation (sending every 10 minutes):

```yaml
alias: "MCZ Stove: Send room temperature to WiFi probe"
mode: single
triggers:
  - trigger: time_pattern
    minutes: "/10"
  - trigger: homeassistant
    event: start
conditions:
  - condition: template
    value_template: >
      {% set t = states('sensor.your_room_temperature_sensor') %}
      {{ is_number(t) and 0 <= (t | float) <= 50 }}
actions:
  - delay:
      seconds: "{{ 15 if trigger.platform == 'homeassistant' else 0 }}"
  - action: mqtt.publish
    data:
      topic: "Maestro/Command"
      payload: >
        {{ {"Command": "WifiSonde_Temperature1",
            "Value": states('sensor.your_room_temperature_sensor') | float | round(1)} | to_json }}
```

Optional Home Assistant template sensor to display `WifiSondeTemperature1` in °C:

```yaml
template:
  - sensor:
      - name: "MCZ WiFi probe 1 temperature"
        unit_of_measurement: "°C"
        device_class: temperature
        availability: >
          {{ is_number(states('sensor.mcz_stove_wifisondetemperature1'))
             and 0 <= (states('sensor.mcz_stove_wifisondetemperature1') | int(-1)) < 254 }}
        state: "{{ (states('sensor.mcz_stove_wifisondetemperature1') | float) / 2 }}"
```

---

## Home Assistant discovery

With `maestro.home-assistant.enabled=true` the gateway publishes retained discovery documents to
`homeassistant/<component>/mcz_stove_<object>/config` for:

```mermaid
flowchart LR
    GW["HomeAssistantDiscovery (hourly refresh)"]
    Disc["homeassistant/{component}/mcz_stove_{object}/config (retained)"]

    subgraph HA["Home Assistant Device: MCZ Stove"]
        Sensors["Sensors & Binary Sensors"]
        Controls["Switches, Numbers, Selects & Buttons"]
    end

    State["Maestro (JSON state)"]
    Cmd["Maestro/Command (JSON commands)"]

    GW -->|"publishes"| Disc
    Disc -.->|"auto-discovers"| HA
    State -->|"value_template"| Sensors
    State -->|"value_template"| Controls
    Controls -->|"command_template"| Cmd
```

* every information field as a `sensor` (or `binary_sensor` for on/off fields), with units and
  device classes where known;
* diagnostic sensor `wifi_sonde_interval_1` (`min`);
* selects: `profile` (`Manual` / `Dynamic` / `Overnight` / `Comfort` / `Power`) and config select
  `room_input` (`Thermostat` / `Stove probe` / `WiFi probe`);
* switches: power, eco mode, silent mode, active mode, chronostat, sleep, sound effects,
  diagnostics;
* numbers: target temperature (17–25 °C, 1 °C steps), boiler setpoint (30–80 °C, 0.5 °C steps),
  power level (1–5), fan speed (0–6);
* buttons: refresh, reset alarm, sync clock.

Entities read state from the JSON document on `Maestro`; switches, numbers, selects and buttons
publish JSON commands to `Maestro/Command`.

All entities share one device (`identifiers: ["mcz_stove"]`). Discovery is retried until the broker
accepts it, then refreshed hourly (`maestro.home-assistant.refresh-interval-ms`) so a broker restart
that loses retained state is recovered automatically.

---

## Health and metrics

| Endpoint | Purpose |
|---|---|
| `GET /actuator/health` | Aggregate health (includes the `maestro` indicator) |
| `GET /actuator/health/maestro` | Stove connection, last frame age, MQTT publish age, queue size |
| `GET /actuator/metrics` | Micrometer metrics |

Custom metrics:

* `maestro.stove.connected`
* `maestro.stove.last_frame.age.seconds`
* `maestro.mqtt.last_publish.age.seconds`
* `maestro.command.queue.size`
* `maestro.frames.received` / `maestro.frames.parse.errors`
* `maestro.commands.received` / `maestro.commands.sent`
* `maestro.mqtt.publish.success` / `maestro.mqtt.publish.failures`

A disconnected stove is reported as `UP` with details by default; set
`maestro.health.fail-on-stove-disconnect=true` for strict `DOWN` behaviour.

---

## Differences from the Python gateway

The stove-facing behaviour, command names, 15 s polling, change-only publishing and the
`Maestro/state` heartbeat are preserved. The MQTT interface is intentionally JSON-only: one state
document on `Maestro` and JSON commands on `Maestro/Command`. Intentional improvements:

| Area | Python | Java |
|---|---|---|
| WebSocket client | `websocket-client` thread loop | JDK `HttpClient` WebSocket, scheduled ping and watchdog |
| MQTT | Paho 1.5 / MQTT 3.1.1 | Camel Paho MQTT 5, single publisher connection |
| Broker down at startup | daemon fails | subscriber route starts when the broker becomes reachable |
| Invalid frame token | exception | token skipped, warning logged, frame still processed |
| Duplicate diagnostics names | diagnostics `DuctedFan1` unreachable | `Diagnostics_DuctedFan1` / `Diagnostics_DuctedFan2` aliases |
| Home Assistant | not supported | MQTT discovery |
| Observability | log file / journald | Actuator health + Micrometer metrics |
| Configuration | `_config_.py` | `application.yaml` + env vars |

The JSON publish topic is `Maestro` (the Python version used `Maestro/`, with a trailing slash).
The command subscription is the exact `Maestro/Command` topic, so per-command topics such as
`Maestro/Command/Power` are no longer used.

---

## Development

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
mvn test          # 62 unit and route tests
mvn spring-boot:run
```

Tests cover frame parsing (temperatures, timespans, special fields, invalid tokens, unknown
firmware fields), command encoding, command registry aliases, change detection, command debounce,
MQTT topic building, MQTT publishing (JSON payloads, heartbeat, retained discovery),
Home Assistant discovery documents, and the Camel frame route.

To run the application without a stove or broker:

```bash
java -jar target/maestrogateway-1.1.2.jar \
  --maestro.stove.auto-connect=false \
  --maestro.mqtt.enabled=false \
  --maestro.home-assistant.enabled=false
```

---

## Troubleshooting

| Symptom | Check |
|---|---|
| `Websocket: connection ... failed` | Can the host ping `192.168.120.1`? Is the stove's Wi-Fi AP connected? |
| No MQTT messages | Is the broker MQTT 5 capable? Check `MAESTRO_MQTT_BROKER_URL`, credentials and the `Status` field on `Maestro`. |
| `MQTT: broker ... not reachable yet` | The subscriber retries every 10 s; the gateway keeps polling the stove. |
| Commands ignored | Publish `{"Command":"…","Value":…}` to `Maestro/Command`. Diagnostics commands require the stove to be off and in diagnostics mode. |
| No Home Assistant entities | Ensure MQTT discovery is enabled in HA, the discovery prefix matches, and the gateway could publish retained messages. |
| Stove state stale | `/actuator/health/maestro` shows the last frame age; the watchdog reconnects after 45 s of silence. |

---

## License

GPL-3.0. This is a derivative work of
[Chibald/maestrogateway](https://github.com/Chibald/maestrogateway), which is based on a script by
[Anthony L](https://github.com/Anthony-55/maestro). See `LICENSE` and `NOTICE`.

Not affiliated with MCZ. "Maestro" is a trademark of its owner.
