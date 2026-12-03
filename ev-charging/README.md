# Smart EV Charging Management System

A Java application that simulates electric-vehicle charging infrastructure: vehicle registration, stations and ports, reservations, charging sessions, and switchable allocation strategies (first-come-first-served, priority-based).

## Requirements

- JDK 17 or newer (`java -version` should show 17+)
- Maven 3.8 or newer (`mvn -version`), or use the Maven built into IntelliJ / Eclipse

## Get the code

```
git clone <repository-url>
cd ev-charging
```

## Build and test

| Command | What it does |
|---|---|
| `mvn compile` | Compiles the code |
| `mvn test` | Runs all JUnit 5 tests |
| `mvn clean` | Deletes the `target/` folder (old build output) |
| `mvn package` | Compiles, tests and builds a runnable jar |

## Run the application

```
mvn compile exec:java
```

or, after `mvn package`:

```
java -jar target/ev-charging-1.0-SNAPSHOT.jar
```

## Project layout

```
ev-charging/
├── pom.xml                  Maven configuration (Java 17, JUnit 5)
├── README.md
├── CONTRIBUTING.md          Branch and teamwork rules
├── .gitignore
└── src/
    ├── main/java/com/team/evcharging/
    │   ├── Main.java        Entry point
    │   ├── common/          Shared enums and exceptions      (Person D)
    │   ├── vehicle/         Vehicle, ElectricVehicle         (Person A)
    │   ├── session/         ChargingSession                  (Person A)
    │   ├── infrastructure/  ChargingStation, ChargingPort    (Person B)
    │   ├── reservation/     Reservation, ReservationService  (Person B)
    │   ├── strategy/        ChargingStrategy + implementations (Person C)
    │   ├── manager/         ChargingManager                  (Person C)
    │   ├── simulation/      Clock, Simulation, scenarios     (Person D)
    │   └── report/          Utilization and session reports  (Person D)
    └── test/java/com/team/evcharging/
        └── (mirror the same packages: one test class per class)
```

## Team

| Person | Area |
|---|---|
| A | Vehicles and charging sessions |
| B | Stations, ports and reservations |
| C | Allocation strategies and ChargingManager |
| D | Simulation, reporting, documentation and setup |

See `CONTRIBUTING.md` for branch rules.

## Demo scenarios

1. Port contention: two vehicles, one port
2. Reservation cancellation
3. First-come-first-served vs priority-based on the same input

(To be completed by Person D.)

## AI Charging Assistant (optional)

A chat panel on the web page lets users talk to the system in natural language: find free ports,
get port recommendations, submit and cancel charging requests, see queue position and charging
progress, understand FCFS vs priority decisions, and compare station load. It uses Google Gemini
(free tier) for understanding and wording. **The Java backend stays in charge**: every fact comes
from `ChargingService`, and the model can never write anything itself.

### Run it

```
set GEMINI_API_KEY=your-key          (Windows)   |   export GEMINI_API_KEY=your-key   (macOS/Linux)
java -cp target\classes com.team.evcharging.api.ApiServer
```

Get a free key at https://aistudio.google.com/apikey. **Without a key the app still works**: the
chat answers common questions by keyword ("basic mode") and everything else on the page is unchanged.

| Environment variable | Purpose | Default |
|---|---|---|
| `GEMINI_API_KEY` (or `GOOGLE_API_KEY`) | Gemini key. Read only from the environment, never logged or sent to the browser. | none (basic mode) |
| `GEMINI_MODEL` | Gemini model name. Change it if Google retires the default. | `gemini-2.5-flash-lite` |
| `EV_ADMIN_TOKEN` | Enables administrator operations in the chat (advance time, change strategy, demo traffic, reset). Users enter it under **Admin** in the chat header. | unset = admin chat operations disabled |
| `GEMINI_BASE_URL` | Alternative Gemini endpoint (used by tests). | Google's endpoint |

### How it is built

New package `com.team.evcharging.ai`; the only existing files touched are `ApiServer` (registers
`/api/chat*`), `ChargingService.stateJson()` (extra read-only fields: priority, arrival, vehicle
power/capacity, energy delivered so far) and `web/index.html` (the chat panel).

| Class | Role |
|---|---|
| `ChatApi` | HTTP endpoints: `GET /api/chat/status`, `POST /api/chat`, `/api/chat/confirm`, `/api/chat/clear` |
| `ChatService` | Conversation memory per browser session, tool-calling loop, confirmation flow, fallback |
| `Tools` | The only way the model touches the backend: read-only views of `stateJson()` and *propose* tools that only stage an action |
| `GeminiClient` / `LlmClient` | Gemini REST client behind a provider-neutral interface |
| `FallbackAssistant` | Keyword answers when the model is missing, rate limited or down |
| `MiniJson` | Small nested JSON reader/writer (the existing `Json` handles flat objects only) |

### Safety rules enforced in Java (not just in the prompt)

- The model cannot submit or cancel anything. It stages an action; the user presses **Confirm** in the UI, and only that click calls `ChargingService`.
- Requests are validated before staging (missing plate/battery/power, percentages, target above current, duplicate active plate).
- A chat can cancel only requests made in that chat (or listed by the page as the user's own).
- Administrator tools are not even offered to the model without a valid token, and the token is re-checked when the action runs.
- Wait-time estimates for queued vehicles are never given (the backend has no reliable forecast). Charging ETA is the backend's own figure.
- Compatibility (connector types) is not modelled by the system, so recommendations consider power and availability only.

### Limits to know about

- The free Gemini tier has small per-minute and per-day quotas, and one question can use 2-3 model calls. When the quota is hit, the chat says so and answers in basic mode.
- The existing `/api/advance`, `/api/strategy`, `/api/demo` and `/api/reset` endpoints are still open to anyone, as before. `EV_ADMIN_TOKEN` only protects the chat route to them.
