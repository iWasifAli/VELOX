# Feature Specification — Public website, downloads and QR access

**Feature directory** `specs/017-public-website`\
**Created** 2026-12-29\
**Status** Draft\
**Input** Let people discover VELOX, preview a vehicle from Pakistan’s market, download the public Android release, create or access an account and scan an invitation from a phone, tablet, desktop or parked car panel.

## User Scenarios & Testing

### User Story 1 - Explore VELOX and install it once (Priority: P1)

A driver sees the six themes on a phone, checks panel requirements and visits the same download page on a parked Android panel.

**Why this priority** The first visit must explain compatibility and give a trustworthy account-free path to the signed APK when it is available.

**Independent Test** Open Home and Download at phone, landscape panel, portrait tablet, ultrawide and desktop sizes. Repeat with complete, missing and invalid public release information.

**Acceptance Scenarios**

1. **Given** a first visit, **When** someone explores the product and theme previews, **Then** they can distinguish the intended cockpit experience from evidence of actual panel compatibility.
2. **Given** a publicly approved signed release, **When** a signed-out visitor opens Download, **Then** they can review its version, compatibility, integrity checksum and parked installation guidance and obtain the APK.
3. **Given** no verified public release, **When** a visitor checks availability, **Then** the page explains the current status and offers no fake or unapproved package.
4. **Given** a visitor browsing from another device, **When** the visitor opens the guide, **Then** the page identifies the target Android panel and explains where to finish installation.

### User Story 2 - Create and access an account (Priority: P1)

A driver uses email verification to create an account or sign in. On a shared device they can end the browser session before leaving.

**Why this priority** An account links a driver to hosted services and must remain optional for downloading and local driving.

**Independent Test** Exercise registration and returning-user access separately with a test mailbox. Try invalid, expired, reused and newly issued codes, plus a deployment without account services.

**Acceptance Scenarios**

1. **Given** an unverified email address, **When** the visitor chooses signup, **Then** the site requests an email verification code and grants no access until successful verification.
2. **Given** a returning driver, **When** they sign in and verify a valid code, **Then** they can identify the active account and sign out without authorizing a vehicle.
3. **Given** failed verification, **When** the driver retries or requests a replacement code, **Then** the page explains recovery, respects rate limits and protects account information.
4. **Given** a signed-out browser, **When** someone revisits Account, **Then** the previous driver's information is hidden until a new verified session exists.
5. **Given** an unavailable account service, **When** the visitor tries to sign in, **Then** the site indicates the limitation without claiming that an email was sent.

### User Story 3 - Scan a panel code or passenger invitation (Priority: P1)

A driver scans a login QR from a trusted panel. A passenger can use the same scanner for a music invitation with a different permission scope.

**Why this priority** Recognizing a QR code must never silently authorize a panel, launch an unknown website or expose a driver's private account.

**Independent Test** Present valid login and passenger codes through the camera, image selection and pasted links. Repeat with camera denial, an expired invitation, an unrelated website, a malformed code and unavailable pairing services.

**Acceptance Scenarios**

1. **Given** a new scan page, **When** a visitor explicitly starts the camera, **Then** the browser may request permission. Stopping, leaving or completing a scan releases camera access.
2. **Given** no usable camera or denied permission, **When** the visitor selects a QR image or pastes a VELOX link, **Then** the same validation and approval rules apply.
3. **Given** a current panel request, **When** the driver has authenticated, **Then** they can review the panel identity and explicitly approve or cancel. Only confirmed service acceptance may display success.
4. **Given** a guest invitation, **When** a passenger explicitly requests admission, **Then** the site leaves the request pending for host approval without requiring a VELOX account or granting account access.
5. **Given** an unrelated, malformed, expired, cancelled or reused request, **When** the site processes it, **Then** no access is granted, no arbitrary destination opens and the visitor can start again.
6. **Given** no reachable pairing service, **When** the visitor reads a recognized code, **Then** the site distinguishes a successful read from an approved connection.

### User Story 4 - Preview a car before installation (Priority: P1)

A visitor uses the public garage to find their car, compare paint colors and save a preview in the current browser.

**Why this priority** A driver should be able to assess the available vehicles and the accuracy of the artwork before installing VELOX or creating an account.

**Independent Test** Visit `/garage` signed out on a phone and a parked panel. Compare the two quick picks against references. Change to an unsupported trim and a different generation. Check the generic body label, paint and save. Reload, request 3D and repeat with graphics and storage blocked.

**Acceptance Scenarios**

1. **Given** a fresh visit, **When** the visitor uses a quick pick or searches the Pakistan catalog by name, alias, year or trim, **Then** the page shows matching identities and describes the available artwork before loading an interactive model.
2. **Given** a selected vehicle, **When** the visitor changes paint and explicitly saves, **Then** the same browser can restore the choice after reload without changing a panel, publishing a vehicle or sending a profile update.
3. **Given** a supported browser, **When** the visitor requests 3D, **Then** the preview shows the selected paint and identifies the model as verified, a study in progress or a generic body style.
4. **Given** an unsupported trim, unavailable graphics or blocked storage, **When** the visitor selects a car, **Then** search, variant and paint remain usable. Unsupported trims get a generic body preview. Graphics failure leaves a labeled poster. No failed save is reported as successful.

### Edge Cases

- A camera request that completes after leaving the page must immediately release its stream. An unreadable photo must permit another attempt.
- A challenge may expire while the driver checks email. Revalidate before approval. If the original request cannot be recovered, ask the driver to scan a fresh code.
- A slow request, repeated tap or browser refresh cannot silently approve multiple pairings. Reject requests for a different purpose.
- A small landscape screen, on-screen keyboard or large text setting must not hide a required action. Permit vertical scrolling and retain visible focus.
- Recommend that drivers stop safely before setup or installation. A browser cannot establish driving state or grant permission to the panel.
- A visitor may change vehicles while a model loads. Clear the previous vehicle immediately. A late result cannot replace the current choice. A shared browser may retain local previews after sign-out, so identify the storage scope and offer removal.

## Requirements

### Functional Requirements

- **FR-001** Provide directly linkable overview, garage, download, login, signup, account and scan pages. Keep public exploration, downloads and passenger invitations available without login.
- **FR-002** Explain cockpit features, six themes, hardware targets, offline operation, optional services, initial installation and future automatic update behavior accurately. Clearly identify prerelease status.
- **FR-003** Offer a download only for a trusted, published signed Android package with complete version and checksum information. Missing or invalid release configuration MUST result in an unavailable state. A separately authorized parked evaluation must identify the exact public GitHub prerelease, package, file size, certificate and SHA-256. Only offer it while no stable package is available. On a failed stable verification, withhold both offers. Explain the absence of Home selection and stable updates before download. Allow a local API and ABI check for the offered preview. Hide incompatible preview links, explain unknown results and keep the inputs out of storage and requests.
- **FR-004** Separate returning-user sign-in from registration. Require successful email verification, support safe retry and sign-out, and restrict account details to the active verified session.
- **FR-005** The scanner MUST require explicit camera activation, stop capture on exit or completion, and offer QR photo and paste alternatives. Process camera frames and selected images locally.
- **FR-006** Recognize only approved first-party VELOX panel and passenger invitations. Reject ambiguous, foreign or expired links. Never treat a decoded QR as authentication or open an arbitrary URL.
- **FR-007** Panel approval MUST require a valid signed-in driver, identification of the intended panel, explicit consent and confirmed service success. Passenger requests MUST remain separate, restricted and subject to driver approval.
- **FR-008** Keep codes, tokens, personal email, camera frames and invitation secrets out of diagnostics and third-party tracking. Provide truthful recovery states when camera, release, login or pairing services are unavailable.
- **FR-009** Preserve accessible names, contrast, keyboard navigation, visible focus, touch reach and reduced motion across phone, tablet, desktop, landscape and portrait panel layouts.
- **FR-010** Provide quick picks, searchable Pakistani vehicles, model year, optional variant and paint selection. Match dedicated images and 3D views to the documented generation, year, market and visible trim. Label prerelease studies as work in progress. For all other choices, show the generic preview for the catalog body style and identify it visibly and accessibly as generic. Never claim that it depicts the actual vehicle.
- **FR-011** Load the interactive vehicle only on request. When graphics fail, retain the matching labeled poster if available. Keep selection, variant, paint and saving available. Stop work when hidden and release the viewer on exit.
- **FR-012** Let visitors save and clear a preview in the current browser without login. Explain shared-browser visibility and unavailable storage. Never send the saved choice to a driver profile, another device or the public catalog.

### Key Entities

- A **browser preview** records the chosen catalog identity and paint locally. Only the [Android garage](../003-vehicle-garage/spec.md) can select a primary dashboard car.
- A **public release** associates an approved package with its version, compatibility, checksum and installation guidance.
- A **browser session** grants access to one verified account until expiry or sign-out.
- A **scan result** identifies the intended purpose and a temporary request. A panel approval and a passenger admission are separate grants.

## Success Criteria

### Measurable Outcomes

- **SC-001** Every page remains usable at 320, 390, 768, 1024 and 1440 pixel widths, a 1024 × 600 panel and an ultrawide 1920 × 720 panel, with zero clipped primary actions or page-wide horizontal scrolling.
- **SC-002** The download matrix gives every signed-out visitor the approved APK when available and compatible and zero package links for missing, invalid, incompatible or unpublished releases.
- **SC-003** No invalid code, unconfigured provider, cancelled operation or signed-out state reveals private account information or reports a successful connection.
- **SC-004** All three QR input methods reject unrelated destinations and respect purpose, expiry and approval. Every camera stop, completed scan and page exit leaves zero active camera streams.
- **SC-005** Every search fixture and quick pick returns the correct identity. Test all seven generic styles for 100% fallback coverage and verify every dedicated accuracy claim separately. Find zero mislabeled previews, zero interactive model requests before a 3D request and zero uploaded choices.
- **SC-006** A saved selection and color survive reload in a storage-enabled browser. Clearing the preview removes it. With storage denied or graphics unavailable, the catalog remains usable and no false confirmation appears.

## Assumptions

The [vehicle catalog](../../docs/design/vehicle-catalog.md) defines matching, asset permissions and preview accuracy. The website needs a published APK, enabled email verification and live pairing services to complete the corresponding production journeys. The scanner can still recognize supported links without claiming authorization. Camera use needs a secure browser context and compatible hardware. See [updates](../016-application-updates/spec.md), [accounts](../011-profiles-cloud-sync/spec.md), [passenger access](../012-passenger-experience/spec.md) and [privacy](../014-safety-privacy/spec.md).
