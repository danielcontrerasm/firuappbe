# Firuapp Design Document

## 1. Purpose

Firuapp is a pet tracking, geofencing, lost-pet coordination, and dog-walking marketplace platform. The FiruApp backend lives in the `pettracker` Spring Boot service and serves REST APIs, a static web dashboard, a GPS TCP listener, notifications, geofence processing, marketplace workflows, and admin operational metrics. Transit tracking is a separate Spring Boot project at `../transit`.

This document defines the current system design, functional and non-functional requirements, data model, runtime architecture, deployment model, sequence flows, and operational considerations.

## 2. Scope

### In Scope

- Owner account registration and login.
- Pet registration and tracker IMEI binding.
- GPS location ingestion through TCP tracker protocol.
- Manual location posting through REST API.
- Location history, latest location, and route retrieval.
- Geofence creation and boundary checks.
- Alerts and owner/volunteer notifications.
- Lost-pet search groups and volunteer coordination.
- Dog walker marketplace, quote, request, chat, active walk tracking, and completion.
- Admin walker management.
- Admin metrics dashboard for HTTP, DB, Hikari, and GPS ingestion signals.
- Transit tracking is documented separately in the sibling [Transit project](../../transit/README.md); it is outside this service boundary.

### Out of Scope

- Native mobile applications.
- Payment processing.
- Real-time map streaming over WebSocket for all location updates.
- Multi-tenant organization separation.
- Full observability stack with Prometheus/Grafana.
- External identity provider integration.

## 3. Current Technology Stack

- Language: Java 21.
- Framework: Spring Boot 3.3.1.
- Web/API: Spring MVC, embedded Tomcat.
- Security: Spring Security, JWT bearer tokens.
- Persistence: Spring Data JPA, Hibernate.
- Database: PostgreSQL with PostGIS.
- GPS TCP: Netty.
- Async jobs: Spring `ThreadPoolTaskExecutor`.
- Notifications: SMTP email and Twilio SMS/WhatsApp.
- Maps/frontend: Static HTML/CSS/JavaScript with Leaflet in the backend service, plus a companion React frontend whose `/walks` route consumes the walker marketplace API.
- Deployment: Docker/Railway.

## 4. Users and Roles

| Role | Description | Main Capabilities |
| --- | --- | --- |
| USER | Pet owner | Manage own pets, locations, routes, geofences, walk requests and dog walks; manage own lost-pet groups and view the lost-pet wall |
| WALKER | Dog walker | Receive walk requests, quote, chat, start walks, send positions, complete walks |
| ADMIN | Platform admin | Manage walkers, view metrics, and access owner, walker, and search-group resources in this backend |

## 5. Functional Requirements

The numbered requirements are maintained in the [requirements catalogue](catalogo-requisitos.md), with names, actors, acceptance criteria, implementation status, code references, and existing tests. The [API traceability matrix](matriz-trazabilidad-api.md) maps the 78 distinct HTTP operations in this repository to those requirements. Transit endpoints are not included.

The catalogue distinguishes behavior observed in code from partial implementations, unresolved product decisions, future capabilities, and external commercial commitments. An implementation reference is not evidence that acceptance tests have passed.

| Area | Requirement IDs |
| --- | --- |
| Authentication and session | RF-AUT-001 through RF-AUT-005 |
| Plans and limits | RF-PLA-001 through RF-PLA-007 |
| Pets | RF-MAS-001 through RF-MAS-010 |
| Permanent sharing and temporary caregivers | RF-ACC-001 through RF-ACC-004; RF-TMP-001 through RF-TMP-009 |
| Locations, routes, geocoding, distance, exports | RF-LOC-001 through RF-LOC-009 |
| Geofences and alerts | RF-GEO-001 through RF-GEO-007; RF-ALT-001 through RF-ALT-003 |
| Search groups, membership, and chat | RF-GRU-001 through RF-GRU-017; RF-CHA-001 through RF-CHA-002 |
| Walker profiles, requests, and walks | RF-PAS-001 through RF-PAS-007; RF-SOL-001 through RF-SOL-007; RF-PSE-001 through RF-PSE-006 |
| GPS protocols, ingestion, and notifications | RF-GPS-001 through RF-GPS-010; RF-NOT-001 through RF-NOT-007 |
| Transit (external service) | RF-TRA-001 through RF-TRA-015; see the sibling `../../transit/README.md`. FiruApp authentication was not carried over |
| Administration and static web client | RF-ADM-001 through RF-ADM-002; RF-WEB-001 through RF-WEB-011 |
| Demonstration data | RF-DEM-001 through RF-DEM-003 |
| Future or currently excluded capabilities | RF-FUT-001 through RF-FUT-008 |
| Commercial and operational commitments | RF-COM-001 through RF-COM-003 |

Sharing and temporary access introduce resource-specific permissions in addition to account roles. Group visibility can be PUBLIC or PRIVATE, while group chat has separate membership checks. A voluntary departure and a manager revocation are tracked separately: a revoked member must request reentry, and only the group creator can approve or reject that request. See the catalogue for precise current behavior and remaining verification gaps.

## 6. Non-Functional Requirements

The detailed, numbered quality requirements and their validation criteria are in the [catalogue](catalogo-requisitos.md#requisitos-no-funcionales).

| Quality area | Requirement IDs |
| --- | --- |
| Security and privacy | RNF-SEG-001 through RNF-SEG-014 |
| Performance and capacity | RNF-REN-001 through RNF-REN-009 |
| Reliability and continuity | RNF-CON-001 through RNF-CON-006 |
| Data integrity and lifecycle | RNF-DAT-001 through RNF-DAT-007 |
| Observability | RNF-OBS-001 through RNF-OBS-005 |
| Deployment and interoperability | RNF-OPE-001 through RNF-OPE-006 |
| Usability and output compatibility | RNF-USA-001 through RNF-USA-005 |
| Maintainability and verification | RNF-MAN-001 through RNF-MAN-005 |

Latency, load, availability, retention, backup, and recovery targets require explicit product/operations decisions. Current queue sizes, pools, caches, indexes, and metrics do not establish measured service guarantees. Proposed targets and incomplete controls are marked accordingly; no application or load tests were executed for this documentation review.

## 7. High-Level Architecture

```mermaid
flowchart TB
    Browser[Web Dashboard / Static UI]
    Tracker[GPS Tracker Device]
    Owner[Pet Owner]
    Walker[Dog Walker]
    Admin[Admin]

    API[Spring Boot REST API]
    GPS[Netty GPS TCP Listener]
    Services[Domain Services]
    DB[(PostgreSQL + PostGIS)]
    SMTP[SMTP Provider]
    Twilio[Twilio SMS / WhatsApp]
    Nominatim[Nominatim Geocoding]

    Owner --> Browser
    Walker --> Browser
    Admin --> Browser
    Browser --> API
    Tracker --> GPS
    GPS --> Services
    API --> Services
    Services --> DB
    Services --> SMTP
    Services --> Twilio
    Services --> Nominatim
```

## 8. Backend Logical Architecture

```mermaid
flowchart LR
    Controllers[Controllers]
    Security[JWT Security Filter]
    Services[Services]
    Repositories[Spring Data Repositories]
    Entities[JPA Entities]
    DB[(PostgreSQL/PostGIS)]
    Async[Async Executors]
    TCP[Netty GPS TCP]

    Security --> Controllers
    Controllers --> Services
    TCP --> Services
    Services --> Repositories
    Repositories --> Entities
    Entities --> DB
    Services --> Async
```

## 9. Core Components

| Component | Responsibility |
| --- | --- |
| `AuthController` | Registration and login |
| `PetController` | Pet CRUD, images, locations, route, lost/found |
| `GeofenceController` | Geofence CRUD with owner/admin access |
| `SearchGroupController` | Lost-pet search group workflows |
| `WalkerMarketplaceController` | Walker marketplace, chats, walks, positions |
| `AdminMetricsController` | Admin system metrics |
| `GpsTcpServer` | TCP listener lifecycle |
| `GpsMessageHandler` | Frame routing and GPS ingestion entrypoint |
| `V41ProtocolDecoder` | V41/JT808 protocol decoding |
| `GpsIngestionService` | Async tracker location persistence |
| `GeofencingService` | Boundary checks and geofence alerts |
| `NotificationService` | Email, SMS, WhatsApp notifications |
| `AdminMetricsService` | DB/Hikari/HTTP/GPS metric aggregation |
| `HttpRequestMetricsService` | In-process HTTP request counters |

## 10. Data Model

### Entity Relationship Diagram

```mermaid
erDiagram
    USERS ||--o{ PET : owns
    USERS ||--o{ WALK_REQUEST : owns
    USERS ||--o{ WALK_MESSAGE : sends
    USERS ||--o{ DOG_WALKER_PROFILE : has
    USERS ||--o{ SEARCH_GROUP : creates
    USERS ||--o{ VOLUNTEER : volunteers

    PET ||--o{ LOCATION : has
    PET ||--o| GEOFENCE : has
    PET ||--o{ ALERT : triggers
    PET ||--o{ SEARCH_GROUP : has
    PET ||--o{ WALK_REQUEST : requested_for
    PET ||--o{ DOG_WALK : walked

    DOG_WALKER_PROFILE ||--o{ WALK_REQUEST : receives
    DOG_WALKER_PROFILE ||--o{ DOG_WALK : assigned
    WALK_REQUEST ||--o{ WALK_MESSAGE : has
    WALK_REQUEST ||--o| DOG_WALK : starts
    DOG_WALK ||--o{ DOG_WALK_POSITION : has

    SEARCH_GROUP ||--o{ VOLUNTEER : includes

```

### Main Entities

| Entity | Purpose |
| --- | --- |
| `User` | Account identity, auth role, contact data |
| `Pet` | Owner pet profile and tracker IMEI binding |
| `Location` | GPS/manual pet position with timestamp and battery metadata |
| `Geofence` | Circular or polygonal boundary per pet |
| `Alert` | Boundary/lost/manual alert record |
| `SearchGroup` | Lost-pet community search group |
| `Volunteer` | User participation in a search group |
| `DogWalkerProfile` | Walker marketplace profile |
| `WalkRequest` | Owner request to a walker |
| `WalkMessage` | Chat message on a walk request |
| `DogWalk` | Active or completed walk derived from request |
| `DogWalkPosition` | Live position updates during dog walk |

## 11. Deployment Architecture

```mermaid
flowchart TB
    Internet[Internet]
    Railway[Railway App Service]
    App[Docker Container: Spring Boot]
    DB[(Railway PostgreSQL + PostGIS)]
    GPSPort[TCP Port 5000]
    HTTPPort[HTTP Port 8080]
    External[SMTP / Twilio / Nominatim]

    Internet --> HTTPPort
    Internet --> GPSPort
    HTTPPort --> Railway
    GPSPort --> Railway
    Railway --> App
    App --> DB
    App --> External
```

### Required Deployment Variables

| Variable | Required | Purpose |
| --- | --- | --- |
| `JWT_SECRET` | Yes | JWT signing key |
| `DATABASE_URL` or Railway DB vars | Yes | PostgreSQL connection |
| `APP_CORS_ALLOWED_ORIGINS` | Recommended | Browser CORS allowlist |
| `APP_TIME_ZONE` | Optional | Defaults to `America/Bogota` |
| `SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE` | Optional | DB pool max size |
| `GPS_INGESTION_CORE_THREADS` | Optional | GPS executor core threads |
| `GPS_INGESTION_MAX_THREADS` | Optional | GPS executor max threads |
| `GPS_INGESTION_QUEUE_CAPACITY` | Optional | GPS executor queue capacity |
| `GPS_LISTENER_WORKER_THREADS` | Optional | Netty worker count; `0` keeps Netty's CPU-based default |
| `GPS_LISTENER_LEGACY_READ_IDLE_TIMEOUT_SECONDS` | Optional | Close identified non-Topin tracker connections after 600 idle seconds by default; `0` disables |
| `GPS_LISTENER_SHUTDOWN_TIMEOUT_SECONDS` | Optional | Deadline for closing GPS clients and event loops |
| `TWILIO_*` | Optional | SMS/WhatsApp notifications |
| `SPRING_MAIL_*` | Optional | Email notifications |
| `JDBC_WATCHDOG_ENABLED` | Temporary only | Kill stale idle DB transactions if explicitly enabled |

## 12. Runtime Threading Model

| Thread Pool | Purpose | Notes |
| --- | --- | --- |
| Tomcat request threads | REST API traffic | Configurable max/min spare |
| Netty event loops | GPS TCP frame handling | Database lookups run on the bounded terminal lookup executor; Topin login waits asynchronously for a cold-cache lookup without blocking the event loop |
| `gpsTerminalLookupExecutor` | Terminal ID cache misses/refreshes | Bounded database lookup work outside Netty; rejection fails closed |
| `gpsExecutor` | Async tracker GPS persistence | Bounded capacity; persistence failures and rejections produce a failed result and withhold a positive location ACK |
| Optional GPS message queue | In-memory buffering before persistence | Volatile; overflow fails the location without a positive ACK; shutdown drains for up to 30 seconds and counts abandoned entries |
| `geofenceExecutor` | Async geofence checks | Used for volunteer notification path |
| `notificationExecutor` | Email/SMS/WhatsApp async work | Isolates slow providers |
| `alertExecutor` | Alert-related async tasks | Separate from HTTP request threads |

## 13. Key Sequence Diagrams

### 13.1 GPS Location Ingestion

```mermaid
sequenceDiagram
    participant Tracker as GPS Tracker
    participant TCP as Netty TCP Listener
    participant Handler as GpsMessageHandler
    participant Decoder as V41ProtocolDecoder
    participant Ingest as GpsIngestionService
    participant DB as PostgreSQL
    participant Geo as GeofencingService
    participant Notify as NotificationService

    Tracker->>TCP: Send V41 frame
    TCP->>Handler: ByteBuf frame
    Handler->>Decoder: decode(frame)
    Decoder-->>Handler: GpsPosition
    Handler->>Ingest: isKnownTerminalIdAsync(...) for JT808 / Topin login
    Note over Handler,Ingest: Both wait asynchronously for cold-cache results; Netty event loops remain free
    Handler->>Ingest: processDecodedLocation(...)
    Ingest->>Ingest: enqueue in bounded executor or optional in-memory queue
    Ingest->>DB: save Location
    Ingest-->>Handler: Persisted, deliberately rejected, or failed
    alt persisted or deliberately rejected
        Handler-->>Tracker: Positive protocol ACK
    else infrastructure failure
        Handler-->>Tracker: Negative ACK or no ACK
    end
    Ingest->>Geo: check geofence
    Geo->>DB: read Geofence / Pet
    Geo->>Notify: send owner/volunteer notifications when outside zone
```

Executor/queue saturation and persistence errors withhold a positive location ACK so devices can retry; the optional queue remains volatile and drains for up to 30 seconds at shutdown. GPS ingestion now rejects invalid fixes, out-of-range coordinates, timestamps outside the shared freshness window, and duplicate/out-of-order points. A cache miss starts a bounded asynchronous terminal lookup; Netty event loops do not query PostgreSQL. See the updated ingestion behavior and remaining deployment limits in the [requirements catalog](catalogo-requisitos.md).

Per terminal, both ingestion modes queue fixes in arrival order. Several terminals can be processed concurrently within one instance. The timestamp check reads collar-origin rows only, so manual and unclassified historical rows stay in history without affecting collar ordering. If geofence submission is rejected after the fix is committed, GPS still reports success and schedules a retry in a separate bounded memory queue. Topin restores the original channel read setting after processing queued logins, and the diagnostic listener sends its position ACK directly.

### 13.2 Manual Location Update

```mermaid
sequenceDiagram
    participant UI as Web UI
    participant API as PetController
    participant PetSvc as PetService
    participant LocSvc as LocationService
    participant Ingest as GpsIngestionService
    participant DB as PostgreSQL

    UI->>API: POST /api/pets/{id}/locations
    API->>PetSvc: findById(id)
    API->>API: owner/admin access check
    API->>LocSvc: save(Location)
    LocSvc->>Ingest: processGpsUpdate(Location)
    Ingest->>DB: save synchronously
    DB-->>Ingest: persisted Location
    Ingest-->>LocSvc: persisted Location
    LocSvc-->>API: LocationDTO
    API-->>UI: 201 Created
```

### 13.3 Geofence Creation and Immediate Check

```mermaid
sequenceDiagram
    participant UI as Web UI
    participant API as GeofenceController
    participant DB as PostgreSQL
    participant Geo as GeofencingService

    UI->>API: POST /api/geofences/circle/{petId}
    API->>DB: load Pet
    API->>API: owner/admin access check
    API->>DB: save Geofence
    API->>DB: find latest Location
    API->>Geo: checkAndAlert(latest)
    API-->>UI: GeofenceResponseDto
```

### 13.4 Dog Walker Request Flow

```mermaid
sequenceDiagram
    participant Owner as Owner
    participant API as WalkerMarketplaceController
    participant Service as WalkerMarketplaceService
    participant DB as PostgreSQL
    participant Walker as Walker

    Owner->>API: POST /api/walk-requests
    API->>Service: createWalkRequest
    Service->>DB: save WalkRequest
    Service-->>Owner: WalkRequestResponse
    Walker->>API: PUT /api/walk-requests/{id}/quote
    API->>Service: quoteWalkRequest
    Service->>DB: update quote/status
    Owner->>API: PUT /api/walk-requests/{id}/decision
    API->>Service: accept/reject/cancel
    Walker->>API: POST /api/walk-requests/{id}/start
    Service->>DB: create DogWalk
    Walker->>API: POST /api/dog-walks/{id}/positions
    Service->>DB: save DogWalkPosition
```

### 13.5 Admin Metrics Dashboard

```mermaid
sequenceDiagram
    participant Admin as Admin UI
    participant API as AdminMetricsController
    participant Metrics as AdminMetricsService
    participant DB as PostgreSQL
    participant Hikari as Hikari Pool
    participant HTTP as HttpRequestMetricsService
    participant GPS as GpsIngestionService

    Admin->>API: GET /api/admin/metrics
    API->>Metrics: getMetrics()
    Metrics->>HTTP: snapshot()
    Metrics->>DB: pg_stat_database / pg_stat_activity
    Metrics->>Hikari: HikariPoolMXBean
    Metrics->>GPS: getDroppedTasks()
    Metrics-->>API: AdminMetricsDto
    API-->>Admin: metrics JSON
```

## 14. API Surface Summary

### Public

- `POST /api/auth/register` (creates an unverified account and sends a confirmation email)
- `GET /api/auth/verify-email?token=...`
- `POST /api/auth/resend-verification`
- `POST /api/auth/login`
- `GET /api/public/walkers`
- `POST /api/walker-applications`

### Authenticated Owner/Walker/Admin

- `GET /api/me`
- `GET /api/pets`
- `POST /api/pets`
- `GET /api/pets/{id}`
- `PUT /api/pets/{id}`
- `DELETE /api/pets/{id}`
- `POST /api/pets/{id}/locations`
- `GET /api/pets/{id}/locations`
- `GET /api/pets/{id}/route`
- `POST /api/geofences/circle/{petId}`
- `POST /api/geofences/polygon/{petId}`
- `GET /api/geofences/{petId}`
- `DELETE /api/geofences/{petId}`
- `POST /api/search-groups`
- `GET /api/search-groups`
- `PUT /api/search-groups/{id}`
- `POST /api/search-groups/{id}/join` (revoked members receive a pending rejoin request)
- `GET /api/search-groups/{id}/rejoin-requests` (creator only)
- `POST /api/search-groups/{id}/rejoin-requests/{requestId}/approve` (creator only)
- `POST /api/search-groups/{id}/rejoin-requests/{requestId}/reject` (creator only)
- `POST /api/search-groups/{id}/leave`
- `GET /api/search-groups/{id}/volunteers`
- `GET /api/search-groups/{id}/member-candidates?q={nameOrEmail}`
- `POST /api/search-groups/{id}/volunteers/{userId}`
- `DELETE /api/search-groups/{id}/volunteers/{userId}`
- `POST /api/walk-requests`
- `GET /api/walk-requests`
- `GET /api/walk-requests/{id}`
- `PUT /api/walk-requests/{id}/quote`
- `PUT /api/walk-requests/{id}/decision`
- `GET /api/walk-requests/{id}/messages`
- `POST /api/walk-requests/{id}/messages`
- `POST /api/walk-requests/{id}/start`
- `GET /api/dog-walks`
- `GET /api/dog-walks/{id}`
- `GET /api/dog-walks/{id}/positions`
- `POST /api/dog-walks/{id}/positions`
- `POST /api/dog-walks/{id}/complete`
- `GET /api/walkers/me`

### Admin

- `GET /api/admin/walkers`
- `POST /api/admin/walkers`
- `PUT /api/admin/walkers/{id}`
- `DELETE /api/admin/walkers/{id}`
- `GET /api/admin/metrics`

## 15. Security Model

```mermaid
flowchart TD
    Request[HTTP Request]
    JWT[JwtAuthFilter]
    Security[Spring Security Rules]
    Controller[Controller]
    Service[Service Access Checks]
    DB[(Database)]

    Request --> JWT
    JWT --> Security
    Security --> Controller
    Controller --> Service
    Service --> DB
```

### Authorization Rules

- `/api/auth/**`, `/api/public/**`, `/api/walker-applications`, static assets, and `/ws/**` are public.
- `/api/admin/**` requires `ROLE_ADMIN`.
- Transit is a separate service. The sibling project README says FiruApp authentication has not been carried over, so this backend does not claim an ADMIN-only policy for Transit.
- All other API routes require authentication.
- Owner-scoped resources must validate owner/admin access in service/controller logic. Normal users are limited to their own pets, routes, geofences, walk requests/dog walks, and search groups (plus the lost-pet wall); admins can access the full scope.

## 16. Database Optimization Design

### Existing Optimization Direction

- Index high-cardinality and time-ordered access patterns:
  - `location(pet_id, timestamp DESC)`
  - `pet(owner_id)`
  - `pet(imei)`
  - `walk_requests(owner_id, created_at DESC)`
  - `walk_messages(walk_request_id, created_at ASC)`
  - `dog_walk_positions(dog_walk_id, recorded_at DESC)`
- Use entity graphs to avoid N+1 fetches in list endpoints.
- Use pagination for list endpoints.
- Limit route history returned to the client.
- Enable Hibernate batch fetch and JDBC batching.

### Future DB Improvements

- Replace large entity reads with DTO projections for high-volume endpoints.
- Partition `location` by time or pet for large-scale GPS history.
- Add retention policy for old high-frequency location points.
- Store raw GPS frame samples for protocol debugging if needed.
- Consider `TIMESTAMPTZ` instead of `LocalDateTime` for canonical timestamp storage.

## 17. Operational Metrics

| Metric | Source | Meaning |
| --- | --- | --- |
| `http.totalRequests` | App filter | Requests handled since start |
| `http.inFlightRequests` | App filter | Currently active requests |
| `http.clientErrorResponses` | App filter | 4xx responses since start |
| `http.serverErrorResponses` | App filter | 5xx responses since start |
| `database.committedTransactions` | `pg_stat_database` | Committed DB transactions |
| `database.rolledBackTransactions` | `pg_stat_database` | Rolled-back DB transactions |
| `database.openConnections` | `pg_stat_activity` | Open sessions for current DB |
| `database.idleInTransactionConnections` | `pg_stat_activity` | Sessions holding open idle transactions |
| `pool.activeConnections` | Hikari MXBean | Currently borrowed connections |
| `pool.threadsAwaitingConnection` | Hikari MXBean | Threads waiting for DB connection |
| `gps.receivedLocations` / `gps.persistedLocations` | GPS ingestion service | Process-local counts used to reconcile receipt and committed writes |
| `gps.rejectedLocations` / `gps.failedTasks` | GPS ingestion service | Deliberately invalid/out-of-order fixes vs infrastructure or capacity failures |
| `gps.droppedTasks` | GPS ingestion service | Direct executor rejections; the failed counter also includes these tasks |

## 18. Failure Modes and Mitigations

| Failure | Impact | Current Mitigation | Future Mitigation |
| --- | --- | --- | --- |
| DB pool exhausted | API latency/errors | Hikari metrics, pool config | Alerts on pool waiters |
| GPS burst overload | Dropped GPS updates | Bounded queue, drop counter | Kafka/queue-based ingestion |
| Long idle DB transactions | Locks/vacuum issues | Optional temporary watchdog | DB-native timeout |
| Notification provider slow | Slow alerts | Async notification executor | Retry queue/dead letter |
| Geocoding provider slow | Slow neighborhood lookups | Configurable provider | Cache geocoding results |
| Invalid tracker timestamp timezone | Wrong persisted time | Configured app timezone parser | Store raw tracker time and canonical UTC |

## 19. Key Design Decisions

| Decision | Rationale |
| --- | --- |
| Single Spring Boot service for API + GPS | Simpler deployment and faster iteration |
| PostgreSQL + PostGIS | Supports relational data and polygon geofences |
| JWT stateless auth | Simple API authentication for static frontend |
| Async tracker ingestion | Keeps TCP handling responsive |
| Hikari pool metrics | Visibility into connection usage |
| App timezone service | Centralizes Colombia/local time handling |
| Optional JDBC watchdog | Temporary emergency tool, disabled by default |

## 20. Open Questions

- Does the physical GPS tracker send timestamps in UTC or local device time for every message type?
- Should location timestamps be migrated to `TIMESTAMPTZ` for canonical storage?
- Should GPS ingestion become a separate worker service?
- Should map updates move to WebSocket/SSE instead of polling?
- What is the desired retention policy for high-frequency GPS points?
- Do admins need historical metrics, or are current in-memory counters sufficient?
- Should payment and ratings be added to the walker marketplace?

## 21. Recommended Roadmap

### Short Term

- Add integration tests using Testcontainers PostgreSQL/PostGIS.
- Add role/access tests for geofence, pet, walk, and search group APIs.
- Add pagination metadata wrappers for list endpoints.
- Add frontend admin metric refresh interval.
- Confirm tracker timestamp semantics with real frame samples.

### Medium Term

- Add Spring Boot Actuator and Micrometer.
- Export metrics to Prometheus/Grafana or Railway observability.
- Add DB-native `idle_in_transaction_session_timeout`.
- Add DTO projections for large list endpoints.
- Add location retention/downsampling policy.

### Long Term

- Split GPS ingestion into a separate service.
- Add durable event queue for GPS and notification processing.
- Add mobile app or PWA.
- Add payments, walker ratings, and dispute handling.
- Add multi-region or high availability deployment model.
