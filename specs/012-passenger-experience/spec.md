# Feature Specification — Passenger music requests

**Feature directory** `specs/012-passenger-experience`\
**Created** 2026-12-29\
**Status** Draft\
**Input** A passenger wants to add a song from their phone while the driver keeps directions, playback and personal information under their control.

## User Scenarios & Testing

### User Story 1 - Invite a passenger (Priority: P1)

A signed-in driver chooses a collection to share, opens a temporary invitation and admits the person who scanned it.

**Why this priority** The invitation must work across separate internet connections without exposing the driver's library or granting account access.

**Independent Test** Use two phones on different networks. Admit one, decline the other and check what each browser can see.

**Acceptance Scenarios**

1. **Given** an authenticated driver with access to passenger hosting, **When** they select a playable list and start a session, **Then** VELOX shows a temporary QR code and an invitation expiry.
2. **Given** a passenger with a phone browser, **When** they scan the code, **Then** they can request admission without installing an app, creating an account or joining the panel's network.
3. **Given** two pending requests, **When** the driver approves only one, **Then** only that browser can see the selected tracks and the other receives no catalog information.
4. **Given** a music invitation, **When** the passenger scans it using the public scanner, **Then** the browser requests permission to join only the music session and never authorizes a panel login.

### User Story 2 - Request a song without interrupting the driver (Priority: P1)

The passenger browses the shared titles and adds a track to the end of the eligible queue. Navigation stays visible.

**Why this priority** The passenger needs useful control with no repeated driver prompts on the road.

**Independent Test** Start guidance and playback with an approved guest, submit two requests, interrupt connectivity and retry one submission.

**Acceptance Scenarios**

1. **Given** a valid session and playable track, **When** the passenger requests it, **Then** the browser shows pending until the panel accepts it, then queued. The current song continues.
2. **Given** a delayed acknowledgment, **When** the same submission is retried, **Then** the queue contains a single addition for that submission.
3. **Given** an unplugged drive or a source with no queue support, **When** a guest selects an affected track, **Then** the guest sees it is unavailable and the driver's source stays unchanged.

### User Story 3 - Close access at the end of the trip (Priority: P2)

**Why this priority** A screenshot of an old invitation must never give access on another drive.

**Independent Test** Keep a passenger page open while the driver revokes the guest, closes the session or changes profile.

**Acceptance Scenarios**

1. **Given** a revoked browser, **When** it attempts another request, **Then** no addition occurs and it sees an ended-access message.
2. **Given** an expired invitation or closed session, **When** another person scans an old QR image, **Then** no track or participant data appears.
3. **Given** an uninterrupted passenger session, **When** the four-hour duration limit is reached, **Then** further requests stop and any new session requires fresh admission.

### Edge Cases

- A driver with no shareable tracks receives guidance on choosing a supported collection before opening a session.
- Loss of internet shows unavailable or pending status. Requests never cross into a new driver profile or replacement session.
- When a hosting limit is reached, explain the limit to the driver and show a neutral unavailable state to passengers. Preserve current playback.

## Requirements

### Functional Requirements

- **FR-001** A signed-in driver MUST be able to start an internet-based session from an unlocked panel and explicitly select the shareable track list.
- **FR-002** Each invitation MUST expire after two minutes, identify the pending passenger by a temporary join label and require explicit approval per browser. Hide the invitation when the host leaves the page and recheck the host identity before each approval.
- **FR-003** The passenger page MUST work in a mobile browser on an independent network, show approved track titles and artists, support search and give accessible request feedback.
- **FR-004** The passenger MUST only be able to request queue additions. Playback, source, volume, calls, navigation, settings, files and account controls MUST remain inaccessible.
- **FR-005** The passenger view MUST omit personal details, full library contents, location, route, contacts and other sessions. It MUST never offer downloads of the driver's music.
- **FR-006** Each accepted request MUST append once without starting playback, changing source, interrupting calls or covering directions. Drivers retain queue control and can stop sharing immediately.
- **FR-007** VELOX MUST support individual revocation, a maximum session duration of four hours and automatic closure on trip end, sign-out or profile change. Discard pending requests and invalidate invitations on closure.

### Key Entities

- A **session** connects one host profile and one approved collection for a limited time.
- An **invitation** admits a browser to the approval step. A **guest** is one admitted browser.
- A **track request** belongs to one guest, one session and one eligible title.

## Success Criteria

### Measurable Outcomes

- **SC-001** An approved passenger can request a track using only a mobile browser and internet access in both same-network and separate-network tests.
- **SC-002** Each of ten accepted requests appears once, including retried submissions, with zero forced playback changes or driver confirmations per song.
- **SC-003** Every denied, expired, revoked and cross-session attempt produces zero queue additions and no new catalog access.
- **SC-004** Under the supported connected workload, the 95th percentile from submitting an eligible request to panel acknowledgement is at most 2 seconds.

## Assumptions

Approval covers requests from the chosen collection for the session. A closed session leaves previously accepted queue items under driver control. [Playback](../005-media-player/spec.md), [accounts](../011-profiles-cloud-sync/spec.md) and [service limits](../013-admin-console/spec.md) determine availability. The [public scanner](../017-public-website/spec.md) handles admission to the approval step.
