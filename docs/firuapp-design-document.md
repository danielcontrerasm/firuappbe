# FiruApp Design Document

## 1. Purpose

FiruApp is a pet tracking, geofencing, lost-pet coordination, and dog-walking marketplace platform. The FiruApp backend lives in the `pettracker` Spring Boot service and serves REST APIs, a static web dashboard, a GPS TCP listener, notifications, geofence processing, marketplace workflows, and admin operational metrics. Transit tracking is a separate Spring Boot project at `../transit`.

This document defines the current system design, functional and non-functional requirements, data model, runtime architecture, deployment model, sequence flows, and operational considerations.

## 2. Scope

### In Scope

- Account registration, email verification, login, and plan management.
- Pet registration, tracker IMEI binding, permanent shares, and temporary caregiver invitations.
- GPS location ingestion through TCP tracker protocol.
- Manual location posting through REST API.
- Location history, latest location, and route retrieval.
- Multiple geofences per pet, individual activation, and boundary checks.
- Alerts and owner/volunteer notifications.
- Lost-pet search groups and volunteer coordination.
- Direct walks by owners or temporary caregivers, with live and historical collar routes.
- Marketplace requests, quotes, chat, owner confirmation, time-limited pet access, walker positions, and completion.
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
- Notifications: Spring Mail/SMTP or Gmail API over HTTPS, plus Twilio SMS/WhatsApp.
- Maps/frontend: Static HTML/CSS/JavaScript with Leaflet in the backend service, plus a companion React frontend whose `/walks` route consumes the walker marketplace API.
- Deployment: Docker/Railway.

## 4. Users and Roles

| Role | Description | Main Capabilities |
| --- | --- | --- |
| USER | Pet owner | Manage own pets, locations, routes, geofences, walk requests and dog walks; manage own lost-pet groups and view the lost-pet wall |
| WALKER | Dog walker | Receive requests, quote, chat, start and complete bookings, send positions, and see a confirmed pet during the authorized interval |
| ADMIN | Platform admin | Manage plans and walkers, view metrics, and administer pets and groups within the resource-specific rules below |

A pet owner or caregiver can hold any account role. Ownership, permanent sharing, temporary invitations, and assignment to a booking grant different permissions. See [authorization rules](#authorization-rules).

## 5. Functional Requirements

The numbered requirements are maintained in the [requirements catalogue](catalogo-requisitos.md), with names, actors, acceptance criteria, implementation status, code references, and existing tests. The [API traceability matrix](matriz-trazabilidad-api.md) maps the 87 distinct HTTP operations across 13 controllers to those requirements. Transit endpoints are not included.

The catalogue distinguishes behavior observed in code from partial implementations, unresolved product decisions, future capabilities, and external commercial commitments. An implementation reference is not evidence that acceptance tests have passed.

| Area | Requirement IDs |
| --- | --- |
| Authentication and session | RF-AUT-001 through RF-AUT-005 |
| Plans and limits | RF-PLA-001 through RF-PLA-007 |
| Pets | RF-MAS-001 through RF-MAS-010 |
| Permanent sharing and temporary caregivers | RF-ACC-001 through RF-ACC-004; RF-TMP-001 through RF-TMP-009 |
| Locations, routes, geocoding, distance, exports | RF-LOC-001 through RF-LOC-009 |
| Geofences and alerts | RF-GEO-001 through RF-GEO-008; RF-ALT-001 through RF-ALT-003 |
| Search groups, membership, and chat | RF-GRU-001 through RF-GRU-017; RF-CHA-001 through RF-CHA-002 |
| Walker profiles, requests, and walks | RF-PAS-001 through RF-PAS-007; RF-SOL-001 through RF-SOL-007; RF-PSE-001 through RF-PSE-012 |
| GPS protocols, ingestion, and notifications | RF-GPS-001 through RF-GPS-010; RF-NOT-001 through RF-NOT-007 |
| Transit (external service) | RF-TRA-001 through RF-TRA-015 document the historical scope. See [TransitGPS](../../transit/README.md) |
| Administration and static web client | RF-ADM-001 through RF-ADM-002; RF-WEB-001 through RF-WEB-012 |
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

Latency, load, availability, retention, backup, and recovery targets require explicit product/operations decisions. Current queue sizes, pools, caches, indexes, and metrics do not establish measured service guarantees. The catalogue identifies proposed targets and incomplete controls.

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
    Mail[SMTP or Gmail API]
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
    Services --> Mail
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
| `AuthController`, `EmailVerificationService` | Registration, single-use confirmation links, resend, and login |
| `UserPlanController`, `PlanPolicy` | Admin plan updates, feature eligibility, and limits |
| `PetController` | Pet CRUD, images, locations, route, lost/found |
| `PetAccessController`, `TemporaryPetAccessController` | Permanent shares, invitations, recurring windows, and revocation |
| `GeofenceController`, `AlertController` | List zones, manage individual zones, and read or dismiss alerts |
| `SearchGroupController` | Lost-pet search group workflows |
| `SearchGroupChatController` | Membership checks, paginated history, latest page, and posting |
| `PetWalkController`, `PetWalkService` | Current walk, direct start and finish, completed history, and collar routes |
| `WalkerMarketplaceController`, `WalkerMarketplaceService` | Walker profiles, requests, negotiation, confirmation, walks, and walker positions |
| `WalkPetAccessController`, `WalkPetAccessService` | Validate booking, assignment, and time window for the limited pet profile |
| `AdminMetricsController` | Admin system metrics |
| `GpsTcpServer` | TCP listener lifecycle |
| `GpsMessageHandler` | Frame routing and GPS ingestion entrypoint |
| `V41ProtocolDecoder` | V41/JT808 protocol decoding |
| `GpsIngestionService` | Async tracker location persistence |
| `GeofencingService` | Boundary checks and geofence alerts |
| `NotificationService`, `GmailApiMailSender` | Select SMTP or Gmail API for email and use Twilio for SMS and WhatsApp |
| `AdminMetricsService` | DB/Hikari/HTTP/GPS metric aggregation |
| `HttpRequestMetricsService` | In-process HTTP request counters |

## 10. Data Model

### Entity Relationship Diagram

```mermaid
erDiagram
    USERS ||--o{ PET : owns
    USERS ||--o{ WALK_REQUEST : owns
    USERS ||--o{ WALK_MESSAGE : sends
    USERS ||--o| DOG_WALKER_PROFILE : has
    USERS ||--o{ SEARCH_GROUP : creates
    USERS ||--o{ VOLUNTEER : volunteers

    PET ||--o{ LOCATION : has
    PET ||--o{ GEOFENCE : has
    PET ||--o{ ALERT : triggers
    PET ||--o{ SEARCH_GROUP : has
    PET |o--o{ WALK_REQUEST : requested_for
    PET |o--o{ DOG_WALK : walked

    DOG_WALKER_PROFILE ||--o{ WALK_REQUEST : receives
    DOG_WALKER_PROFILE |o--o{ DOG_WALK : assigned
    WALK_REQUEST ||--o{ WALK_MESSAGE : has
    WALK_REQUEST |o--o| DOG_WALK : books
    USERS |o--o{ DOG_WALK : starts_directly
    USERS ||--o{ DOG_WALK : owns
    DOG_WALK ||--o{ DOG_WALK_POSITION : has

    SEARCH_GROUP ||--o{ VOLUNTEER : includes
    SEARCH_GROUP ||--o{ SEARCH_GROUP_MESSAGE : contains
    SEARCH_GROUP ||--o{ VOLUNTEER_REJOIN_REQUEST : receives
    PET ||--o{ PET_ACCESS : shares
    PET ||--o{ TEMPORARY_PET_ACCESS : grants

```

### Main Entities

| Entity | Purpose |
| --- | --- |
| `User`, `EmailVerificationToken` | Identity, role, plan, contact data, email verification state and token hash |
| `Pet` | Owner pet profile and tracker IMEI binding |
| `PetAccess`, `TemporaryPetAccess` | Shared account or time-bounded invitation with acceptance, schedule, permissions, and revocation |
| `Location` | Position with timestamp, battery metadata, and `trackerRecorded` to identify collar fixes |
| `Geofence` | One circle or polygon with its own `enabled` flag, true by default |
| `Alert` | Boundary/lost/manual alert record |
| `SearchGroup` | Lost-pet community search group |
| `Volunteer`, `VolunteerRejoinRequest` | Membership, revocation, and creator review of reentry requests |
| `SearchGroupMessage` | Group chat message with sender and timestamp |
| `DogWalkerProfile` | Walker marketplace profile |
| `WalkRequest` | Booking with optional pet and schedule, quote, status, and `ownerConfirmedAt` |
| `WalkMessage` | Chat message on a walk request |
| `DogWalk` | In-progress, completed, or cancelled walk. Direct walks store `startedBy`. Booked walks reference a request and walker profile |
| `DogWalkPosition` | Walker-submitted positions for a marketplace walk |

## 11. Deployment Architecture

```mermaid
flowchart TB
    Internet[Internet]
    Railway[Railway App Service]
    App[Docker Container: Spring Boot]
    DB[(Railway PostgreSQL + PostGIS)]
    GPSPort[TCP Port 5000]
    HTTPPort[HTTP Port 8080]
    External[SMTP or Gmail API / Twilio / Nominatim]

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
| `APP_VERIFICATION_BASE_URL` | Set for deployed links | Public backend origin for verification and caregiver invitations |
| `NOTIFICATIONS_EMAIL_PROVIDER` | Optional | Defaults to `smtp`. Select `gmail-api` for HTTPS |
| `SPRING_MAIL_*` | SMTP | Mail server, credentials, and timeouts |
| `NOTIFICATIONS_EMAIL_FROM` | Required for Gmail API | Sender mailbox. SMTP falls back to `SPRING_MAIL_USERNAME` |
| `GMAIL_CLIENT_ID`, `GMAIL_CLIENT_SECRET`, `GMAIL_REFRESH_TOKEN` | Gmail API | Credentials for the sender's OAuth client and offline authorization |
| `JDBC_WATCHDOG_ENABLED` | Temporary only | Kill stale idle DB transactions if explicitly enabled |

### Email delivery

`NotificationService.sendEmail` calls the configured provider synchronously. Registration returns `emailSent` and keeps the unverified account if submission fails. A resend replaces the previous verification token. Invitation creation also attempts delivery, but its response describes the grant and does not confirm delivery.

Gmail mode validates the sender and required OAuth settings at startup. `GmailApiMailSender` serializes token refresh, reuses a token while more than 30 seconds remain, and sends a MIME message over HTTPS. Success requires a 2xx response with a message ID. A 401 invalidates the cached token for the next send. There is no automatic resend or SMTP fallback. See the [setup guide](../README.md#configuration).

## 12. Runtime Threading Model

| Thread Pool | Purpose | Notes |
| --- | --- | --- |
| Tomcat request threads | REST API traffic | Configurable max/min spare |
| Netty event loops | GPS TCP frame handling | Database lookups run on the bounded terminal lookup executor; Topin login waits asynchronously for a cold-cache lookup without blocking the event loop |
| `gpsTerminalLookupExecutor` | Terminal ID cache misses/refreshes | Bounded database lookup work outside Netty; rejection fails closed |
| `gpsExecutor` | Async tracker GPS persistence | Bounded capacity; persistence failures and rejections produce a failed result and withhold a positive location ACK |
| Optional GPS message queue | In-memory buffering before persistence | Volatile; overflow fails the location without a positive ACK; shutdown drains for up to 30 seconds and counts abandoned entries |
| `geofenceExecutor` | Evaluate saved locations | A bounded retry queue holds geofence checks rejected after tracker persistence |
| `notificationExecutor` | Asynchronous owner and volunteer notifications | Includes after-commit group listeners with new read-only transactions |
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
    Note over Handler,Ingest: Cold-cache lookup runs outside the Netty event loop
    Handler->>Ingest: processDecodedLocation(...)
    Ingest->>Ingest: enqueue in bounded executor or optional in-memory queue
    opt Accepted fix
        Ingest->>DB: Save collar location
        Ingest->>Geo: Submit check after persistence
    end
    Ingest-->>Handler: Persisted, deliberately rejected, or failed
    alt persisted or deliberately rejected
        Handler-->>Tracker: Positive protocol ACK
    else infrastructure failure
        Handler-->>Tracker: Negative ACK or no ACK
    end
    opt Asynchronous check for a saved fix
        Geo->>DB: Load enabled zones for the pet
        Geo->>Notify: Notify if zones exist and the fix is outside all of them
    end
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
    API->>PetSvc: addLocation(id, request, authentication)
    PetSvc->>PetSvc: Check owner/admin and parse time
    PetSvc->>LocSvc: save(Location)
    LocSvc->>Ingest: processGpsUpdate(Location)
    Ingest->>DB: save synchronously
    DB-->>Ingest: persisted Location
    Ingest-->>LocSvc: persisted Location
    LocSvc-->>PetSvc: LocationDTO
    PetSvc-->>API: LocationDTO
    API-->>UI: 201 Created
```

### 13.3 Geofence creation and activation

```mermaid
sequenceDiagram
    participant Client
    participant API as GeofenceController
    participant Geo as GeofencingService
    participant DB as PostgreSQL
    Client->>API: POST /api/geofences/circle/{petId}
    API->>Geo: createCircle
    Geo->>DB: Check owner or admin and count all saved zones
    Geo->>DB: Save enabled zone and find latest location
    opt Latest location exists
        Geo->>Geo: Check against all enabled zones
    end
    API-->>Client: GeofenceResponseDto
    Client->>API: PUT /api/geofences/{petId}/{geofenceId}/enabled
    API->>Geo: setEnabled
    Geo->>DB: Validate ownership and zone ID, update enabled
    API-->>Client: Updated GeofenceResponseDto
```

Circle and polygon creation both check the latest fix. A toggle only changes future evaluations. Disabled zones still consume plan capacity. A fix triggers a boundary alert only when at least one zone is enabled and none contains it. Circles include the radius boundary. Polygon checks use JTS `contains`, which excludes points on the edge.

### 13.4 Direct walks and marketplace bookings

Both start paths take a pessimistic write lock on the pet when one is present. A direct start returns any existing active walk. A booking start returns the same active booking on retry and rejects a different active walk for that pet with `409`. Request changes, including position writes and completion, lock the booking so they cannot race past cancellation.

```mermaid
sequenceDiagram
    participant Client as Owner or temporary caregiver
    participant Walk as PetWalkService
    participant DB as PostgreSQL
    Client->>Walk: POST /api/pets/{petId}/walks/start
    Walk->>DB: Lock pet, check access, find active walk
    alt No active walk
        Walk->>DB: Save IN_PROGRESS walk with startedBy
    end
    Walk-->>Client: walkId, startedAt, directWalk, canFinish
    opt Direct walk
        Client->>Walk: GET /api/pets/{petId}/walks/{walkId}/route
        Walk->>DB: Check permissions and read collar fixes in time order
        Walk-->>Client: Walk metadata, canViewRoute, points
        Client->>Walk: POST /api/pets/{petId}/walks/{walkId}/finish
        Walk->>DB: Recheck access and complete the specified walk once
        Walk-->>Client: Current state
    end
```

`PetWalkService` reconstructs direct routes from `location` rows with `tracker_recorded=true` between start and completion (or now), ordered by timestamp and ID. The query loads the whole interval. Completed walks with no fixes still appear in history. Timestamps without a unique offset in the application time zone are skipped. The same ambiguity check applies to the walker's latest collar fix.

```mermaid
sequenceDiagram
    participant Owner
    participant Market as WalkerMarketplaceService
    participant DB as PostgreSQL
    participant Walker
    participant Access as WalkPetAccessService
    Owner->>Market: Create request with pet
    Market->>DB: Save PENDING request
    Walker->>Market: Quote (NEGOTIATING)
    Owner->>Market: Confirm (ACCEPTED)
    Market->>DB: Record ownerConfirmedAt
    Walker->>Market: Start accepted booking
    Market->>DB: Create DogWalk and mark both IN_PROGRESS
    Walker->>Access: GET /api/walk-requests/{id}/pet
    Access->>DB: Verify assignment, matching walk, owner, pet, and time window
    Access-->>Walker: Limited profile with lastLocation and expiresAt or 403
    Walker->>Market: Send phone position
    Market->>DB: Save DogWalkPosition
    alt Walker completes
        Walker->>Market: Complete walk
        Market->>DB: Mark both COMPLETED
    else Owner cancels
        Owner->>Market: Cancel booking
        Market->>DB: Mark both CANCELLED and set completedAt
    end
```

For a booking with a pet, `durationMinutes` defaults to 60. The scheduled start uses the application time zone and defaults to the actual start. Pet access opens at the latest of scheduled start, actual start, and confirmation. It ends at the earlier start plus the duration, exclusive, or as soon as either record leaves `IN_PROGRESS`. Expiry limits profile access without completing the walk. An older accepted request with no `ownerConfirmedAt` needs explicit confirmation before start. Repeating a confirmed acceptance preserves the timestamp.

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
    Metrics->>GPS: Read ingestion counters and queue depth
    Metrics-->>API: AdminMetricsDto
    API-->>Admin: metrics JSON
```

## 14. API Surface Summary

See the [API matrix](matriz-trazabilidad-api.md) for controller ownership, permissions, and requirements for each route.

### Public

- `POST /api/auth/register` (creates an unverified account and attempts email delivery)
- `GET /api/auth/verify-email?token=...`
- `POST /api/auth/resend-verification`
- `POST /api/auth/login`
- `GET /api/public/walkers`
- `POST /api/walker-applications`
- `GET /api/temporary-access/accept?token=...` and `POST /api/temporary-access/accept?token=...`

### Authenticated users

#### Account, pets, and sharing

- `GET /api/me`
- `GET /api/pets`
- `POST /api/pets`
- `GET /api/pets/{id}`
- `PUT /api/pets/{id}`
- `DELETE /api/pets/{id}`
- `GET /api/pets/{id}/image`
- `POST /api/pets/{id}/lost` and `POST /api/pets/{id}/found`
- `GET /api/pets/locations`
- `POST /api/pets/{id}/locations`
- `GET /api/pets/{id}/locations`
- `GET /api/pets/{id}/route`
- `GET /api/pets/{id}/route/range`
- `GET /api/pets/{id}/neighborhood`
- `GET /api/pets/{id}/walk-distance/week`
- `GET /api/pets/{id}/history/export`
- `GET /api/pets/{petId}/shares` and `POST /api/pets/{petId}/shares`
- `DELETE /api/pets/{petId}/shares/{userId}`
- `GET /api/pets/{petId}/temporary-access` and `POST /api/pets/{petId}/temporary-access`
- `DELETE /api/pets/{petId}/temporary-access/{accessId}`

#### Direct walks

- `GET /api/pets/{petId}/walks/current`
- `POST /api/pets/{petId}/walks/start`
- `POST /api/pets/{petId}/walks/{walkId}/finish`
- `GET /api/pets/{petId}/walks/history`
- `GET /api/pets/{petId}/walks/{walkId}/route`

#### Alerts and geofences

- `GET /api/alerts`
- `DELETE /api/alerts/{id}`
- `POST /api/geofences/circle/{petId}`
- `POST /api/geofences/polygon/{petId}`
- `GET /api/geofences/{petId}`
- `PUT /api/geofences/{petId}/{geofenceId}/enabled` with `{"enabled":false}` or `{"enabled":true}`
- `DELETE /api/geofences/{petId}/{geofenceId}` (one zone)
- `DELETE /api/geofences/{petId}` (all zones)

#### Search groups and chat

- `POST /api/search-groups`
- `GET /api/search-groups`
- `GET /api/search-groups/{id}`
- `GET /api/search-groups/{id}/image`
- `GET /api/search-groups/pet/{petId}`
- `GET /api/search-groups/my`
- `GET /api/search-groups/my/rejoin-options`
- `GET /api/search-groups/{id}/messages` and `POST /api/search-groups/{id}/messages`
- `GET /api/search-groups/{id}/messages/latest`
- `PUT /api/search-groups/{id}`
- `POST /api/search-groups/{id}/close`
- `POST /api/search-groups/{id}/join` (revoked members receive a pending rejoin request)
- `GET /api/search-groups/{id}/rejoin-requests` (creator only)
- `POST /api/search-groups/{id}/rejoin-requests/{requestId}/approve` (creator only)
- `POST /api/search-groups/{id}/rejoin-requests/{requestId}/reject` (creator only)
- `POST /api/search-groups/{id}/leave`
- `GET /api/search-groups/{id}/volunteers`
- `GET /api/search-groups/{id}/member-candidates?q={nameOrEmail}`
- `POST /api/search-groups/{id}/volunteers/{userId}`
- `DELETE /api/search-groups/{id}/volunteers/{userId}`

#### Marketplace bookings and positions

- `POST /api/walk-requests`
- `GET /api/walk-requests`
- `GET /api/walk-requests/{id}`
- `GET /api/walk-requests/{id}/pet` (assigned walker only)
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

- `GET /api/admin/users`
- `PUT /api/admin/users/{userId}/plan`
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

Public paths include `/api/auth/**`, `/api/public/**`, `/api/walker-applications`, `/api/temporary-access/accept` (requires an invitation token), static dashboard assets, `/ws/**`, and `/error`. Other HTTP operations require authentication. `/api/admin/**` also requires `ROLE_ADMIN`. TransitGPS enforces its own policies in the sibling service.

| Action | Required access |
| --- | --- |
| List geofences | Pet access, including a permanent share or currently active temporary invitation |
| Create, toggle, or delete zones | Pet owner or admin |
| Check current walk or start directly | Pet owner or caregiver with active, accepted temporary access. A permanent share or admin role alone is insufficient |
| Finish directly | Pet owner or the direct starter while still authorized. If a grant expires, the owner can finish |
| Read live direct route | Pet access permits metadata. Points require location permission. With no history permission, points begin no earlier than the current location grant, including acceptance and today's recurring start |
| Read completed direct routes or history | History permission and a walk start inside the viewer's plan window (30/90/365 days, unrestricted for admins) |
| Confirm a booking | Request owner only, even when the caller is an admin |
| Read the booked pet | Assigned `WALKER` only. Both records must match on pet, owner, and profile within the confirmed interval |
| Read or post group chat | Admin, creator, pet owner, or active volunteer. Closed groups allow reads only |

Direct walk GETs and the booked pet endpoint return `Cache-Control: no-store`. The dashboard also discards stale pet responses when a session or selected request changes and clears the rendered profile at expiry.

## 16. Database Optimization Design

### Existing Optimization Direction

- Index high-cardinality and time-ordered access patterns:
  - `location(pet_id, timestamp DESC)` plus a partial index for collar fixes
  - `dog_walks(pet_id, started_at DESC)` for completed direct walks
  - `dog_walks(pet_id)` unique where `started_by_id IS NOT NULL AND status = 'IN_PROGRESS'`
  - `pet(owner_id)`
  - `pet(imei)`
  - `walk_requests(owner_id, created_at DESC)`
  - `walk_messages(walk_request_id, created_at ASC)`
  - `dog_walk_positions(dog_walk_id, recorded_at DESC)`
- Use entity graphs to avoid N+1 fetches in list endpoints.
- Use pagination for list endpoints.
- Limit ordinary pet route results. Direct walk routes load all qualifying fixes, so large sessions can use more memory.
- Enable Hibernate batch fetch and JDBC batching.

### Schema upgrades

The [bootstrap script](../src/main/resources/schema.sql) adds `geofence.enabled` with default true, `walk_requests.owner_confirmed_at` without backfilling consent, and `dog_walks.started_by_id`. It permits null booking and walker references on direct walks. The unique partial index covers direct walks only. Both services use a pet lock to prevent overlapping starts across the two flows. The script still includes legacy Transit tables, although FiruApp exposes no Transit endpoints.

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
| `gps.droppedTasks` | GPS ingestion service | Dropped direct-mode tasks also count as failed |
| `gps.messageQueueEnabled` / `gps.messageQueueDepth` | GPS ingestion service | Optional queue status and pending locations |
| `gps.enqueuedMessages` / `gps.processedQueuedMessages` / `gps.droppedMessages` | GPS ingestion service | Activity and drops in queued mode |

## 18. Failure Modes and Mitigations

| Failure | Impact | Current Mitigation | Future Mitigation |
| --- | --- | --- | --- |
| DB pool exhausted | API latency/errors | Hikari metrics, pool config | Alerts on pool waiters |
| GPS burst overload | Dropped GPS updates | Bounded queue, drop counter | Kafka/queue-based ingestion |
| Long idle DB transactions | Locks/vacuum issues | Optional temporary watchdog | DB-native timeout |
| Notification provider slow | Delayed alerts, registration, or invitations | Async owner and volunteer alerts, provider timeouts | Durable delivery and failure reporting |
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
- Exercise concurrent marketplace and direct starts together, grant expiry during a walk, and upgrades with older bookings in PostgreSQL/PostGIS.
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
