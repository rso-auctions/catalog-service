# catalog-service

[![CI main](https://github.com/rso-auctions/catalog-service/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/rso-auctions/catalog-service/actions/workflows/ci.yml?query=branch%3Amain)
[![CI dev](https://github.com/rso-auctions/catalog-service/actions/workflows/ci.yml/badge.svg?branch=dev)](https://github.com/rso-auctions/catalog-service/actions/workflows/ci.yml?query=branch%3Adev)

Microservice of the [RSO Auctions](https://github.com/rso-auctions) platform. It owns items, categories,
photos and listing moderation. Other services reach it via REST and GraphQL (frontend), gRPC (auction-service)
and NATS JetStream events.

> Status: items, moderation, the public catalog (GraphQL), gRPC for auction-service and the events of auctions work.
> Photos are stored and served; the function that makes their sizes (thumbnail-function) runs in Azure and in Docker
> Compose. Photos of submitted items are checked by Azure AI Content Safety, as a hint for the moderator.

## Tech stack

- Java 25, Quarkus 3.40 (LTS)
- PostgreSQL, Liquibase migrations, Hibernate ORM with Panache, MapStruct
- gRPC (Quarkus gRPC), contracts from [rso-auctions/contracts](https://github.com/rso-auctions/contracts)
- Maven (wrapper included)

## Requirements

- JDK 25
- Docker: in dev and test mode Quarkus Dev Services starts PostgreSQL automatically
- A GitHub token in `GITHUB_TOKEN` for the `contracts` artifact from GitHub Packages, which requires one even for
  public packages. With the GitHub CLI (once: `gh auth refresh -h github.com -s read:packages`):

  ```shell
  export GITHUB_TOKEN=$(gh auth token)
  ```

  `.mvn/maven.config` makes Maven use [`.mvn/settings.xml`](.mvn/settings.xml) instead of `~/.m2/settings.xml`, and
  a remote repository filter (`.mvn/rrf`) asks GitHub Packages only for `si.fri.rso.auctions` artifacts.

## Running locally

```shell
./mvnw quarkus:dev
```

The service starts on <http://localhost:8081/catalog>. Useful endpoints:

| Endpoint | Purpose |
| --- | --- |
| `GET /catalog/api/v1/categories` | All categories of the tenant |
| `POST /catalog/api/v1/items`, `GET/PUT/DELETE /catalog/api/v1/items/{id}`, `POST /catalog/api/v1/items/{id}/submit`, `GET /catalog/api/v1/me/items` | Items (see [Items](#items)) |
| `PUT /catalog/api/v1/items/{id}/photo`, `GET /catalog/api/v1/items/{id}/photos/{photoId}/{size}` | Photos (see [Photos](#photos)) |
| `POST /catalog/graphql`, `GET /catalog/graphql/schema.graphql` | Public catalog over GraphQL (see [Public catalog](#public-catalog-graphql)) |
| `GET /catalog/api/v1/moderation/items`, `POST /catalog/api/v1/moderation/items/{id}/approve` and `/reject` | Moderation (see [Moderation](#moderation)) |
| `/catalog/q/health/live` | Liveness probe |
| `/catalog/q/health/ready` | Readiness probe (database and gRPC server) |
| `/catalog/q/openapi` | OpenAPI document |
| `/catalog/q/swagger-ui` | Swagger UI |
| `/catalog/q/dev-ui` | Quarkus Dev UI (dev mode only) |

API requests (`/catalog/api/...`) must name the tenant in the `X-Tenant-Id` header:

```shell
curl -H 'X-Tenant-Id: avto' http://localhost:8081/catalog/api/v1/categories
```

Endpoints that need a signed-in user check the token against the Keycloak of Docker Compose (platform repository,
`compose/`), on `http://localhost:8180`; without it running, the public endpoints still work.

## Events from auction-service (NATS)

[`AuctionEventsConsumer`](src/main/java/si/fri/rso/auctions/catalog/events/AuctionEventsConsumer.java) reads
auction-service's stream `AUCTIONS` on NATS JetStream with a durable pull consumer, and
[`ItemAuctionEvents`](src/main/java/si/fri/rso/auctions/catalog/events/ItemAuctionEvents.java) applies each event
in a transaction of the event's tenant:

| Event (subject) | Change | Repeated or late |
| --- | --- | --- |
| `AuctionScheduled` (`auction.<tenant>.AuctionScheduled`) | the item `APPROVED` → `IN_AUCTION` | the same auction again: nothing, also when it is over by now; deleted meanwhile (no item): nothing, logged; any other status: nothing, logged |
| `AuctionEnded` | outcome `SOLD`: `IN_AUCTION` → `SOLD`; `NO_BIDS` or `RESERVE_NOT_MET`: back to `APPROVED`, the seller can auction it again | the same auction again, or an earlier one while the next is running: nothing |

Other events of the stream (every bid) are not delivered to this service at all.

- **Which auction.** An unsold item can be auctioned again, so its status alone cannot tell a repeated event of the
  previous auction from the current one. The item therefore remembers its latest auction (`items.auction_id`): the
  same auction's start, or another auction's end, changes nothing.
- **In order.** The consumer takes one event at a time, over all replicas (`maxAckPending` 1). An event that failed
  and waits for its next attempt holds back the ones after it, so the end of an auction never overtakes its start.
  The price is that one event that keeps failing stops all of them; every tenth attempt is logged as an error.
- **Only its own tenants.** The consumer's subject filter lists the tenants of this copy
  (`auction.avto.AuctionScheduled`, `auction.avto.AuctionEnded`, …), and an event whose payload names another tenant than its subject is dropped.
  The premium copy has a consumer of its own name (`catalog-service-premium`): copies sharing one durable consumer
  would split its messages between them.
- **At least once, idempotent.** An event is acknowledged only after its transaction commits; a crash in between
  delivers it again, and the handler changes nothing the second time. A passing failure (the database is down) is
  delivered again after a pause that grows with each attempt (`rso.events.retry-delay`, 5 s, times the attempt, at
  most 1 min), without a limit: dropping the event would leave the item in the wrong status for good.
- **Broken events are dropped** (`term`): no JSON, an unknown tenant or outcome, an id that is no UUID. They are logged as
  errors and never block the events after them.
- **NATS away.** The service starts and serves its API without NATS (the connection opens in the background); the
  client reconnects on its own, and the consumer is created as soon as NATS answers and the stream exists. Every
  30 s it checks that the durable consumer still exists and creates it again if it was deleted. Pulls expire after 10 s with idle heartbeats, so after an outage
  the consumer pulls again within about 15 s (measured on Docker Compose: 12 s after NATS was back). Events published
  meanwhile wait in the stream.
- **Deploy this service before a producer of new events.** An event type the running version does not know is
  acknowledged and skipped, and widening the subject filter does not bring back events published before. To recover,
  delete the durable consumer: it is created again within 30 s and reads the whole stream (7 days) once more.
- **A tenant added later** gets its events from the consumer's current position on: older events of that tenant
  in the stream are not replayed.
- Tests: [`AuctionEventsConsumerTest`](src/test/java/si/fri/rso/auctions/catalog/events/AuctionEventsConsumerTest.java)
  against a real NATS with JetStream (Testcontainers, the version the cluster runs).

## Metrics

`GET /catalog/q/metrics` answers in the Prometheus format, only inside the cluster (the gateway blocks `/q/` paths).
Besides what Quarkus measures itself (HTTP requests, gRPC calls, JVM, connection pool), `catalog_auction_events_total`
counts the events from auction-service by `type` and `result`: `handled`, `retried` (failed, delivered again) and
`dropped` (malformed), and `catalog_photo_checks_total` the [photo checks](#photo-check) by `result` (`CLEAR`, `FLAGGED`,
`NOT_CHECKED`). Dashboards and the setup are in
[`platform`](https://github.com/rso-auctions/platform#monitoring).

## Logging

Outside dev mode and tests every log line is a JSON object on the console, collected into Loki
([`platform`](https://github.com/rso-auctions/platform#logs-and-alerts)). Its `mdc` holds what
[`LogContext`](src/main/java/si/fri/rso/auctions/catalog/logging/LogContext.java) knows about the current work:

- `tenant`, set wherever the current tenant is set, also outside requests;
- `requestId`, the gateway's `X-Request-Id`. A request without a valid one gets a new id. It is also in the answer.

A gRPC call from auction-service brings the id in the metadata `x-request-id`, so one id finds the request in both
services. An alert looks for the text of the line about a dropped event (`AuctionEventsConsumer`). Change the rule in
`platform` together with the line.

## gRPC

catalog-service serves `rso.auctions.catalog.v1.CatalogService` (contract in
[contracts](https://github.com/rso-auctions/contracts/blob/main/src/main/proto/rso/auctions/catalog/v1/catalog_service.proto))
on its own plain-text HTTP/2 port, **9000** (a random free port in tests). Only auction-service calls it, inside the cluster;
the API gateway does not expose it.

| RPC | Purpose |
| --- | --- |
| `GetItemForAuction` | Owner, title, category, status and thumbnail of an item, checked by auction-service before it schedules an auction |

- **Tenant:** the `x-tenant-id` metadata header, validated by `TenantGrpcInterceptor` (the gRPC counterpart of
  `TenantRequestFilter`). It is registered on the tenant services only, so the standard gRPC health service works
  without a tenant.
- **Errors:** `INVALID_ARGUMENT` for a missing or unknown tenant or an `item_id` that is not a UUID, `NOT_FOUND` if
  the tenant has no such item, `UNAVAILABLE` if the database cannot be reached (the one status worth retrying) and
  `INTERNAL` with a generic message for anything else. `GrpcExceptionHandlerProvider` maps the exceptions for all
  gRPC services and logs unexpected ones; class names and SQL never reach the client.
- **Health:** the standard `grpc.health.v1.Health` service, without a tenant.
- **Load balancing:** a gRPC client keeps one HTTP/2 connection, so through the normal Service all its calls would
  go to one pod. Clients therefore use the headless Service `catalog-service-headless`, which resolves to all ready
  pods, with round robin: target `dns:///catalog-service-headless:9000` and load-balancing policy `round_robin`
  (auction-service uses SmallRye Stork with DNS discovery of the fully qualified name
  `catalog-service-headless.rso.svc.cluster.local`). Clients look up the pods again when a connection closes, so the
  server closes every connection after at most 60 s (`rso.grpc.server.max-connection-age`, running calls get 30 s
  more, `GrpcConnectionAgeCustomizer`): after a scale-out, new pods get calls within about a minute.
- The handler is blocking (Hibernate ORM) and runs on a worker thread; it sets the tenant with `TenantScope`.

## Multitenancy

Each tenant (auction house) has its own PostgreSQL schema, `tenant_<id>`, in the service's database.

- `TenantRequestFilter` reads `X-Tenant-Id` and rejects a missing (`TENANT_MISSING`) or unknown
  (`TENANT_UNKNOWN`) tenant with `400`.
- `SchemaTenantResolver` points Hibernate at the tenant's schema. Without a tenant the query fails; it never falls
  back to a shared schema.
- `TenantScope` sets the tenant for code that does not run in an HTTP request (NATS consumers, gRPC handlers):
  `tenantScope.call("avto", () -> categoryService.getAll())`.
- `TenantSchemaMigrator` creates every tenant's schema on startup and applies the Liquibase changelog to it, under
  a PostgreSQL advisory lock so several pods can start at once. Quarkus' own `migrate-at-start` only covers the
  default schema, so it is disabled. Raw JDBC must name the schema in table names (`tenant_avto.categories`).

**Trust model.** The service trusts `X-Tenant-Id`. In the cluster the API gateway must *overwrite* it from the
request host (Envoy Gateway `requestHeaderModifier.set`, not `add`), and only the gateway may reach the pods
(NetworkPolicy, not in place yet). A signed-in user must also belong to that tenant (see [Security](#security)).

**Adding a tenant** means adding its id to `rso.tenants.ids` and a rolling restart; the schema is created on
startup. Until every pod has restarted, old pods answer `TENANT_UNKNOWN` for the new tenant.

## Items

A seller lists an item as a draft, edits it, and submits it for review; a moderator approves or rejects it; only
approved items can go to auction. The life cycle (`ItemState.canMoveTo`, the one place that knows it; every status
change goes through `ItemEntity.moveTo`):

```
┌──────── withdraw ────────┐
▼                          │
DRAFT ──── submit ────▶ PENDING_REVIEW ──approve──▶ APPROVED ──auction──▶ IN_AUCTION ──sold──▶ SOLD
▲                          │                        ▲                        │
└── edit ── REJECTED ◀── reject                     └─────── not sold ───────┘
```

The auction transitions come from auction-service events ([Events from auction-service](#events-from-auction-service-nats)):
`AuctionScheduled` puts the item in auction, `AuctionEnded` sells it or gives it back. The statuses and who sees an
item:

| Status | Meaning | Seen by | Seller may change | Seller may delete |
| --- | --- | --- | --- | --- |
| `DRAFT` | being written by the seller | seller, moderators | yes | yes |
| `PENDING_REVIEW` | waiting for a moderator; the seller can withdraw it to a draft | seller, moderators | no | no (withdraw first) |
| `REJECTED` | rejected by a moderator; a change makes it a draft again | seller, moderators | yes | yes |
| `APPROVED` | can be put up for auction | everyone | no | yes |
| `IN_AUCTION` | an auction is scheduled or running | everyone | no | no |
| `SOLD` | sold in an auction | everyone | no | no |

Deleting an approved item can race with auction-service scheduling an auction for it: between the auction's
creation and its event (usually under a second), the item is still `APPROVED` and can be deleted or withdrawn. The
event then finds no approved item and changes nothing (logged as a warning); closing that gap fully would need a
reservation over gRPC.

| Endpoint | Who | Result |
| --- | --- | --- |
| `POST /api/v1/items` | role `seller` | `201` with the new draft and a `Location` header |
| `GET /api/v1/items/{id}` | anyone who may see it (table above) | `200`; an item the user may not see answers `404`, as if it did not exist |
| `GET /api/v1/me/items` | role `seller` | the seller's items in every status, most recently changed first |
| `PUT /api/v1/items/{id}` | the item's seller | `200` with the new version; title, description and category are replaced |
| `DELETE /api/v1/items/{id}` | the item's seller | `204` |
| `POST /api/v1/items/{id}/submit` with `{"version"}` | the item's seller | `200`; the draft goes to the moderation queue (`PENDING_REVIEW`) |
| `POST /api/v1/items/{id}/withdraw` with `{"version"}` | the item's seller | `200`; the item leaves the queue and is a draft again |

**Concurrent changes.** Every item has a `version`. Updates, submissions, withdrawals and reviews send the version
they were based on; if the item changed since (another tab, a moderator), the request is refused with `409`
`VERSION_CONFLICT` and the client loads the item again, so no change is lost silently. The status is checked before
the version: a second click on "submit" gets `INVALID_STATUS_TRANSITION` (already submitted), which says more. Two
requests that pass the version check at the same moment are stopped by the entity's own `@Version` on write
(`ItemConcurrencyTest`). An update that changes nothing keeps the version. A delete needs no version:
the seller deletes the item whatever changed in it.

**Errors** carry `{"code", "message"}`; clients branch on the code:

| Status | Code | When |
| --- | --- | --- |
| `400` | `VALIDATION_FAILED` | a field is missing, blank or too long (title up to 200, description up to 4000, rejection reason up to 1000 characters) |
| `400` | `UNKNOWN_CATEGORY` | the tenant has no such category |
| `400` | `MALFORMED_REQUEST` | the body is no JSON, or a field has the wrong type (a text for `version`, a malformed UUID) |
| `403` | `NOT_ITEM_OWNER` | the item is public but belongs to another seller |
| `403` | `OWN_ITEM` | a moderator tries to review their own item |
| `404` | `ITEM_NOT_FOUND` | no such item in the tenant, or the user may not see it |
| `404` | `NOT_FOUND` | no such endpoint, or an id in the path that is no UUID |
| `409` | `ITEM_NOT_EDITABLE` | the seller may not change or delete the item in its status (table above) |
| `409` | `INVALID_STATUS_TRANSITION` | the life cycle does not allow it, e.g. submitting an item twice or approving a draft |
| `409` | `VERSION_CONFLICT` | the item changed since the version the request was based on |
| `415` | `UNSUPPORTED_MEDIA_TYPE` | the endpoint does not accept the body's `Content-Type` |

Missing or invalid tokens (`401`) and missing roles (`403`) come without a body, from Quarkus security.

The rules live in `ItemServiceImpl` and `ModerationServiceImpl` (visibility and ownership), `ItemState` (the life
cycle, which statuses are public, editable and deletable) and `ItemEntity` (status and version checks of every
change); the resources only check the role. `Location` headers carry the public address: the service takes the
scheme from `X-Forwarded-Proto` (and the port from `X-Forwarded-Port`). Through the gateway only the gateway sets
them; a caller that reaches the pod directly can set them too, but that changes only the addresses in its own
responses. The OpenAPI document marks the operations that need a token (`bearer`).

## Photos

An item has at most one photo. It is part of what a moderator reviews, so it changes only while the item is a draft or
rejected.

```
seller ──PUT photo──▶ catalog-service ──▶ container photos (original, private)
                                              │ event: new blob
                                              ▼
                                        thumbnail function
                                              │
browser ◀──GET──── catalog-service ◀── container photo-versions (thumbnail, large)
```

| Endpoint | Who | Result |
| --- | --- | --- |
| `PUT /api/v1/items/{id}/photo?version=` with the image as the body | the item's seller | `200` with the item; JPEG, PNG or WebP, at most 5 MB |
| `GET /api/v1/items/{id}/photos/{photoId}/{size}`, size `thumbnail` or `large` | anyone with the address | the image; the addresses are in the item (`thumbnailUrl`, `photoUrl`) |

- **The original is never shown.** Phones write the place where a photo was taken into the file. The function writes
  new files without it, and only those have an address. Until they exist (usually seconds) the address answers `404`
  `PHOTO_NOT_READY`.
- **Browsers read through this service**, not from storage: both containers are private, and the tenant from the host is
  the first part of every blob's name, so one tenant's address finds nothing on another tenant's host. The addresses
  need no token, since pages load images without one. For an item that is not public they are known only to those who
  see the item (random ids).
- **A new photo gets a new id**, so an address never changes its content and browsers keep it for a year.
- **The type is recognized by the content**, not by the `Content-Type` header.
- **Order of writes.** The service checks that the seller may change the item, stores the file, then changes the item. If
  the item changed meanwhile, the file is deleted again. A replaced or deleted photo is deleted after the transaction
  commits, in the background. If that fails, a warning is logged and an unused file stays in storage.
- **Without storage** (not configured, or down) photos answer `503` `PHOTOS_UNAVAILABLE` and everything else works. One
  call to storage takes at most 7 s, with one retry. An upload makes one or two.
- **Limits in one pod:** 8 uploads at a time, since each holds the whole photo in memory, and 40 downloads, so that slow
  storage cannot take all worker threads. Above that the answer is `503` `PHOTOS_BUSY` with `Retry-After`, at once.
- **A damaged file** passes if its first bytes are those of an image. The function then cannot make the sizes, and the
  address keeps answering `404`. The seller sees that in the list of items and can choose another photo.

| Status | Code | When |
| --- | --- | --- |
| `400` | `INVALID_PHOTO` | the body is no JPEG, PNG or WebP, or is bigger than 5 MB (above 10 MB Quarkus answers `413` without a code) or did not arrive whole |
| `404` | `PHOTO_NOT_READY` | the sizes are not made yet, or there is no such photo |
| `503` | `PHOTOS_UNAVAILABLE` | Blob Storage does not answer |
| `503` | `PHOTOS_BUSY` | too many photos at once in this pod; try again after `Retry-After` seconds |

Tests: `PhotoResourceTest` against [Azurite](https://learn.microsoft.com/azure/storage/common/storage-use-azurite), the
emulator of Blob Storage (Testcontainers), `PhotoStorageDownTest` and `PhotoStorageHangsTest` (storage that accepts a
connection and never answers). In dev mode the service uses Azurite on
`localhost:10000`, which Docker Compose in `platform` runs.

## Photo check

When an item with a photo is submitted, the service asks
[Azure AI Content Safety](https://learn.microsoft.com/azure/ai-services/content-safety/overview) what is in the photo and
shows the answer to the moderator. It is only a hint: nothing is approved or rejected because of it.

1. After the transaction of the submission commits, a virtual thread takes the 1600 px version (small enough for the API,
   and without the place where the photo was taken). It waits up to a minute for the function to make it.
2. `POST {endpoint}/contentsafety/image:analyze` returns a severity (0, 2, 4, 6) for hate, self-harm, sexual content and
   violence. Those from `rso.photo-check.min-severity` up are stored with the item.
3. The moderation queue returns them as `photoCheck`: `{"status", "concerns"}`. Other endpoints leave it `null`, so the
   seller does not see it.

| `status` | When |
| --- | --- |
| `IN_PROGRESS` | no outcome yet, less than 3 minutes after the submission |
| `CLEAR` | nothing found |
| `FLAGGED` | something found, listed in `concerns`: `HATE`, `SELF_HARM`, `SEXUAL`, `VIOLENCE`, `OTHER` |
| `NOT_CHECKED` | no key set, no answer, no photo versions, or the pod stopped during the check |

- **Failures.** One try takes at most 5 s to connect and 5 s to answer. No answer, `429` and `5xx` are tried twice
  more, about a second apart; other answers (e.g. a wrong key) are not. After that a warning is logged and the item
  stays `NOT_CHECKED` until it is submitted again. Submitting and reviewing work the same all the time.
- **At most two checks at a time in one pod**, because of memory and the free tier's 5 requests per second.
- **The outcome does not change the item's version**, so a decision made on the item as it was before the outcome came
  is still accepted. It is stored only if the item still waits for review with the same photo, together with the
  photo's id (`checked_photo_id`), so it never counts for another photo.
- **Photos under 50 pixels on a side** are refused by Content Safety, so they stay `NOT_CHECKED`.

Tests: `PhotoCheckTest`, with a small HTTP server in place of Content Safety.

## Moderation

Moderators (realm role `moderator`) review the submitted items of their tenant:

| Endpoint | Result |
| --- | --- |
| `GET /api/v1/moderation/items` | the queue: items in `PENDING_REVIEW`, longest waiting first (by `submittedAt`), without the moderator's own |
| `POST /api/v1/moderation/items/{id}/approve` with `{"version"}` | `APPROVED`; the item becomes public and can go to auction |
| `POST /api/v1/moderation/items/{id}/reject` with `{"version", "reason"}` | `REJECTED`; the seller sees `rejectionReason` (up to 1000 characters) |

A moderator who also sells cannot review their own item (`403` `OWN_ITEM`); their queue leaves those out, and
another moderator reviews them. The seller corrects a rejected item
(it becomes a draft and keeps the reason, so the seller still sees what to fix) and submits it again, which clears
the reason. Who reviewed an item and when is stored (`reviewed_by`, `reviewed_at`) but not exposed yet. The queue
has no paging; a tenant's queue is expected to stay short. catalog-service publishes no events of its own yet (the
stream `CATALOG`, through an outbox table, comes when another service needs them).

## Public catalog (GraphQL)

Browsing goes through GraphQL at `/catalog/graphql`, so the web app asks for exactly the fields a list or a detail
page needs; writing stays on REST. Everyone may read it, with or without a token. The schema is served at
`/catalog/graphql/schema.graphql`.

```graphql
{
  items(categoryCode: "VEHICLES", search: "golf", page: 0, size: 20) {
    items { id title thumbnailUrl status category { code name } approvedAt }
    totalCount totalPages hasNext
  }
  item(id: "3f1c2a9e-5b7d-4e8f-9a01-23456789abcd") { title description }
  categories { code name }
}
```

| Query | Result |
| --- | --- |
| `items(categoryCode, search, statuses, page, size)` | public items, most recently approved first. `statuses` defaults to `[APPROVED, IN_AUCTION]` (`SOLD` on request; an empty list or `null` means the default); `search` matches part of the title, case-insensitive, up to 100 characters; `page` 0 to 10000, `size` 1 to 100 (default 20; `null` means the default); a page past the end is empty |
| `item(id)` | the item if it is public, otherwise `null` |
| `categories` | the categories of the tenant, by name |

The catalog type (`CatalogItem`) carries only what everyone may see: no seller id, no rejection reason. Paging is by
page number with a total count, which suits a list with page links; a tenant's catalog is small enough for the
count. The title search is a `like` on the lowercased title, which Postgres checks row by row among the public items;
fine at this size (a trigram index would be the next step). The index on `(status, reviewed_at desc)` serves a list of
one status in order; for the default two statuses Postgres sorts the matches.

**Limits.** The endpoint is public and every top-level field (also each alias) runs as its own task with its own
database connection, so a request may cost at most 60 fields (`instrumentation-query-complexity`), nest 5 levels
deep and have 1000 tokens. A list page with categories needs about 15.

**Tenant and errors.** The GraphQL endpoint is no JAX-RS resource, so `TenantRequestFilter` and
`TenantClaimFilter` do not run for it; the `@GraphQlTenant` interceptor makes the same checks. As usual in
GraphQL, failures come with status `200` and an `errors` entry whose `extensions.code` carries the REST code
(`TENANT_MISSING`, `TENANT_UNKNOWN`, `TENANT_MISMATCH`); invalid arguments and too costly requests have
`extensions.classification` `ValidationError`. Unexpected failures reach the client only as "System error" and are
logged. An invalid token is still `401`, as authentication runs before any endpoint.

## Security

The service checks the access tokens that Keycloak issues for the web app (realm `rso-auctions`, client
`auction-web`), sent as `Authorization: Bearer <token>`. It reads the realm's signing keys from Keycloak and then
checks every token locally: signature, expiry (10 s tolerance for clock differences), issuer and audience
(`rso-api`, the client's audience mapper). It fetches the keys again when a token names a key it does not know yet
(Keycloak rotated them), and it never asks Keycloak's introspection endpoint: a bearer value that is not a signed JWT
is simply `401`.

| Rule | Where | Answer |
| --- | --- | --- |
| Reading (categories, approved items) is public, without a token or with a valid one | no annotation | `401` for an invalid or expired token, also here |
| Writing needs a role (`seller`, `moderator`, …, the realm roles in `realm_access.roles`) | `@RolesAllowed` with constants from `security/Roles` | `401` without a valid token, `403` without the role |
| A signed-in user acts only in their own tenant: the token's `tenant` claim must equal `X-Tenant-Id` | `TenantClaimFilter` on every REST request with a token, `@GraphQlTenant` on GraphQL | `403` `TENANT_MISMATCH` (GraphQL: error with that code) |

The `tenant` claim comes from a user attribute that only Keycloak administrators can set, so a user cannot move
themselves into another auction house; the gateway sets `X-Tenant-Id` from the host. Together they stop a user of one
house from using their token on another house's host. The OpenAPI document declares the bearer scheme, and
operations with `@RolesAllowed` reference it.

**Order of the checks:** the token is checked first (proactive authentication, before the request reaches the REST
layer), then `@RolesAllowed`, then the JAX-RS filters `TenantRequestFilter` (`X-Tenant-Id`) and `TenantClaimFilter`.
So a protected endpoint called without a token answers `401` even when the tenant header is missing too; every
check still has to pass.

**gRPC is not covered.** The gRPC server (port 9000, `GetItemForAuction`) takes no token: only auction-service calls
it, from inside the cluster, and the Service is not routed by the gateway. It relies on the network for that; the
NetworkPolicies that would allow only auction-service's pods are not in place yet (the AKS cluster has no network
policy engine, see the platform repository).

**Where Keycloak is:** `QUARKUS_OIDC_AUTH_SERVER_URL`, the realm URL as the pod reaches it
(`http://keycloak:8080/auth/realms/rso-auctions` in the cluster, Helm `config.oidc.authServerUrl`). Keycloak tells the
service the issuer its tokens carry. On AKS that is its fixed public address (`hostname`), and
`config.oidc.issuer` stays empty. On kind it has none and tells its in-cluster URL instead of the gateway address the browser used, so the expected issuer is set
explicitly (`config.oidc.issuer`, env `QUARKUS_OIDC_TOKEN_ISSUER`; `values-dev.yaml` sets the kind gateway's).

If Keycloak cannot be reached at startup, the service starts anyway: anonymous requests work, every request with a
token answers `401` (public reads too), and the service connects to Keycloak again on the next request with a
token.

**Tests** sign their own tokens: `support/TestTokenKeys` makes a key pair for each test run (no key is stored in the
repository) and gives the service its public key; `support/TestTokens` builds Keycloak-shaped tokens and changes
one part at a time (role, tenant, audience, issuer, expiry). `SecurityTest` covers the rules above against
test-only endpoints.

## Tests and build

```shell
./mvnw verify
```

GitHub Actions ([`ci.yml`](.github/workflows/ci.yml)) runs the same `verify` on every push to `dev` and `main`
and on pull requests into `dev` and `main`; it can also be started by hand.

## Container image

After a green build on `dev` or `main` (a push or a manual run; never on pull requests), CI packs the tested
application into a JVM image and pushes it to GitHub Container Registry, `ghcr.io/rso-auctions/catalog-service`:

| Tag | When |
| --- | --- |
| full commit SHA, e.g. `b3b70d3…` | every push; immutable, this is what gets deployed |
| `latest` | pushes to `main` only |

The push uses the workflow's own `GITHUB_TOKEN` (`packages: write`), so no personal token is stored.

The cluster pulls the image without an image pull secret, which needs a public package. GHCR creates a new package
as private even for a public repository, so after the first push it is made public once by hand: package page →
Package settings → Change visibility → Public.

Building the image locally:

```shell
./mvnw package
docker build -f src/main/docker/Dockerfile.jvm -t catalog-service .
```

## Kubernetes (Helm)

The Helm chart is in [`helm/catalog-service`](helm/catalog-service). `values.yaml` holds the defaults,
`values-dev.yaml` (local kind cluster) and `values-prod.yaml` (AKS) what differs per environment.
`values-tenant-premium.yaml` goes on top of either for the premium tenant's own copy (below).

| Resource | Content |
| --- | --- |
| Deployment | the service, with startup, liveness and readiness probes on `/catalog/q/health/*`; replicas spread over nodes |
| Service | `ClusterIP` with HTTP on 8080 and gRPC on 9000; with release name `catalog-service` it is reachable in its namespace as `catalog-service` |
| Service `-headless` | headless (no cluster IP), gRPC on 9000 only: `catalog-service-headless` resolves to the pods, for client-side load balancing of gRPC (see [gRPC](#grpc)) |
| ConfigMap | runtime configuration as environment variables (tenants, JDBC URL, user, NATS URL, durable consumer name, Keycloak realm URL and issuer, log levels, JVM heap share) |
| PodDisruptionBudget | only with more than one replica: a node drain takes down at most one replica at a time |

`values.schema.json` validates the values (e.g. tenant ids follow the same rule as in the service), and
`image.tag` is required, so a deployment never falls back to an unknown image.

The database password is not part of the chart: it comes from an existing Secret (`catalog-db`, key `password`). So does
the connection string of the storage account for [photos](#photos) (`photosSecret`; without a name there the service runs
without photos). On AKS it is the Secret `photos-storage`, created from the Terraform output of `platform`.
Address and key of Content Safety for the [photo check](#photo-check) come from `photoCheckSecret` (on AKS
`content-safety`); the pods also start if that Secret does not exist.
The database itself (the `catalog-db` service and Secret) is deployed from the
[`platform`](https://github.com/rso-auctions/platform) repository.

Local deployment to a kind cluster named `rso`:

```shell
kind create cluster --name rso
# database: in the platform repository
helm upgrade --install catalog-db helm/postgres -f values/catalog-db.yaml --kube-context kind-rso -n rso --create-namespace --wait
# service: here
./mvnw package -DskipTests
docker build -f src/main/docker/Dockerfile.jvm -t ghcr.io/rso-auctions/catalog-service:dev .
kind load docker-image ghcr.io/rso-auctions/catalog-service:dev --name rso
helm upgrade --install catalog-service helm/catalog-service -f helm/catalog-service/values-dev.yaml \
  --kube-context kind-rso -n rso
```

**Premium tenant.** The tenant `premium` gets its own copy of the service in the namespace `tenant-premium`, with
its own database there (silo), while the other tenants share the copy in `rso` (pool). The same chart, with
[`values-tenant-premium.yaml`](helm/catalog-service/values-tenant-premium.yaml) on top: only the tenant `premium`, one
replica, Keycloak by its full name in `rso`. The namespace itself (quota, limits, network policy) and the gateway
route come from the [`platform`](https://github.com/rso-auctions/platform#premium-tenant) repository:

```shell
helm upgrade --install catalog-service helm/catalog-service -f helm/catalog-service/values-dev.yaml \
  -f helm/catalog-service/values-tenant-premium.yaml --kube-context kind-rso -n tenant-premium
```

## Continuous delivery to AKS

Every push to `main` (and a manual run of the CI workflow on `main`) deploys the new image to the AKS cluster
`rso-cluster`, namespace `rso`, after the build and image jobs succeed. The `deploy` job in
[`ci.yml`](.github/workflows/ci.yml):

1. logs in to Azure with GitHub OIDC: the managed identity `github-deployer` trusts tokens of this repository's
   `prod` environment only, so no Azure password or kubeconfig is stored in GitHub;
2. checks that the cluster is running. The cluster is stopped most of the time to save credits; then the job skips
   the deployment with a warning and stays green (GitHub still lists it as a deployment to `prod`). After starting
   the cluster, open that run and use *Re-run jobs → deploy*: it deploys the already built image. A manual run of the
   CI workflow on `main` (Actions → CI → Run workflow) also works, but builds and tests again;
3. fetches the cluster credentials. The identity has the *Azure Kubernetes Service Cluster User Role*, but the
   cluster uses Kubernetes RBAC with local accounts (no Entra ID), so these credentials are a cluster-admin
   certificate: whoever can run this job controls the whole cluster. That is why the `prod` environment accepts only
   the `main` branch (Settings → Environments → prod → Deployment branches);
4. checks that the `catalog-db` Secret exists, i.e. that the database from `platform` is installed;
5. runs `helm upgrade --install` with `values-prod.yaml` and `image.tag` set to the commit SHA, waits until the new
   pods are ready and rolls back to the previous release if they are not within 6 minutes.
6. does the same for the premium tenant's copy in the namespace `tenant-premium` (with `values-tenant-premium.yaml`
   on top), if that namespace has its `catalog-db` Secret; otherwise it skips it with a notice.

Deployments never run in parallel: a newer run on `main` waits for the running one instead of cancelling it. If
several runs wait, only the newest is kept, so the latest commit wins.

| Setting | Where |
| --- | --- |
| `AZURE_CLIENT_ID`, `AZURE_TENANT_ID`, `AZURE_SUBSCRIPTION_ID` | organization variables (not secrets: they are identifiers) |
| resource group, cluster, namespace | `env` at the top of `ci.yml` |
| trust between GitHub and Azure | federated credential `catalog-service-prod` on `github-deployer`, subject `repo:rso-auctions@346349661/catalog-service@1455813886:environment:prod` (GitHub's ID-based form: organization and repository with their numeric ids) |

## Configuration

Configuration lives in `src/main/resources/application.properties`. Runtime properties can be overridden
without rebuilding through an environment variable (Quarkus naming: `quarkus.http.port` → `QUARKUS_HTTP_PORT`).
Build-time properties are fixed when the image is built; changing them needs a new build.

| Property | Purpose | Default | Changeable at |
| --- | --- | --- | --- |
| `quarkus.http.port` | HTTP port | `8080` (`8081` in dev mode) | runtime |
| `quarkus.datasource.jdbc.url` | PostgreSQL JDBC URL | none (Dev Services in dev/test) | runtime |
| `quarkus.datasource.username` | Database user | none (Dev Services in dev/test) | runtime |
| `quarkus.datasource.password` | Database password, from a Kubernetes Secret in the cluster | none (Dev Services in dev/test) | runtime |
| `rso.tenants.ids` | Comma-separated tenant ids (`[a-z]([a-z0-9_]{0,29}[a-z0-9])?`: lower-case letters, digits and `_`, not at the end), env `RSO_TENANTS_IDS` | none in prod, startup fails without it (`avto,tech` in dev/test) | runtime |
| `quarkus.hibernate-orm.multitenant` | Multitenancy strategy | `SCHEMA` | build time |
| `rso.nats.url` | NATS server, env `RSO_NATS_URL` | `nats://localhost:4222` (`nats://nats:4222` in the cluster, the full name `nats.rso.svc.cluster.local` from the premium namespace) | runtime |
| `rso.events.consumer-name` | Durable consumer name of this copy, unique per deployment | `catalog-service` (`catalog-service-premium` for the premium copy) | runtime |
| `rso.events.retry-delay` | Pause before a failed event is delivered again (times the attempt, at most 1 min), and between looks for the stream | `5s` | runtime |
| `rso.photos.connection-string` | Storage account for photos, from a Kubernetes Secret in the cluster, env `RSO_PHOTOS_CONNECTION_STRING` | none in prod, photos answer `503` without it (Azurite on `localhost:10000` in dev) | runtime |
| `rso.photos.originals-container`, `rso.photos.versions-container` | Containers for uploads and for the function's output | `photos`, `photo-versions` | runtime |
| `rso.photos.max-size-bytes` | Biggest accepted photo | `5242880` (5 MB) | runtime |
| `rso.photo-check.endpoint`, `rso.photo-check.key` | Azure AI Content Safety, from a Kubernetes Secret in the cluster, env `RSO_PHOTO_CHECK_ENDPOINT`, `RSO_PHOTO_CHECK_KEY` | none; photos are not checked without them | runtime |
| `rso.photo-check.min-severity` | A category counts from this severity up | `2` | runtime |
| `rso.photo-check.timeout-ms` | For connecting and for the answer, each try | `5000` | runtime |
| `rso.photo-check.wait`, `rso.photo-check.pause` | How long to wait for the photo's 1600 px version, and how often to look | `60s`, `2s` | runtime |
| `quarkus.http.root-path` | Path prefix of all endpoints, used by the gateway | `/catalog` | build time |
| `quarkus.datasource.db-kind` | Database type | `postgresql` | build time |
| `quarkus.grpc.server.port` | gRPC port | `9000` (random in tests) | runtime |
| `quarkus.oidc.auth-server-url` | Keycloak realm URL for checking tokens, env `QUARKUS_OIDC_AUTH_SERVER_URL` | none in prod, startup fails without it (Compose's Keycloak `http://localhost:8180/...` in dev) | runtime |
| `quarkus.oidc.token.issuer` | Expected `iss` of the tokens, when it differs from what Keycloak announces, env `QUARKUS_OIDC_TOKEN_ISSUER` | as announced by Keycloak (`http://auctions.localhost:8000/...` in dev) | runtime |
| `quarkus.oidc.token.audience` | Required `aud` of the tokens | `rso-api` | runtime |
| `quarkus.smallrye-graphql.instrumentation-query-complexity`, `…-query-depth`, `parser-max-tokens` | Cost limits of one GraphQL request | `60`, `5`, `1000` | runtime |
| `quarkus.http.proxy.proxy-address-forwarding`, `quarkus.http.proxy.allow-x-forwarded` | Take scheme, port and client address from the gateway's `X-Forwarded-*` headers | `true` | runtime |
| `rso.grpc.server.max-connection-age` | gRPC connections are closed after this age, so clients find new pods | `60s` | runtime |

## Project structure

```
src/main/java/si/fri/rso/auctions/catalog
├── api            REST, GraphQL (api/graphql) and gRPC (api/grpc) inbound adapters, OpenAPI specs in api/specs
├── metrics        The service's own Prometheus metrics
├── logging        Tenant and request id for every log line
├── lib/dto        API data transfer objects
├── service        Business logic (interfaces + impl)
├── persistence    Entities and repositories
├── photos         Photos in Azure Blob Storage
├── photocheck     Automatic check of photos with Azure AI Content Safety
├── mappers        Entity ↔ DTO mapping
├── events         NATS JetStream: the consumer of auction-service's events
├── exceptions     Domain exceptions and their HTTP mappers
├── security       Roles, the current user, and the tenant check of signed-in users
└── tenancy        Tenant resolution, schema per tenant, migrations per tenant
src/main/resources  Configuration; Liquibase migrations in db/changelog
src/main/docker     Dockerfile
src/test            Tests
```

## Branching strategy

- `main`: production; every merge deploys to the AKS cluster (when it is running, see above).
- `dev`: day-to-day development; merged into `main` at milestones.
