# The VELOX public website

The first visit should answer three questions. What will the cockpit look like? Can I preview my own car? Can I install VELOX on this panel today? The website also handles email verification and invitation review. Recommend that drivers stop safely before using the site on a panel.

[Website requirements](../../specs/017-public-website/spec.md) · [Vehicle catalog](vehicle-catalog.md) · [Frontend decisions](frontend.md) · [Acceptance journeys](../product/user-journeys.md)

## First impression

The cinematic blue hero places the car against a mountain road, leaving room for the headline, release status and actions. A single local landscape image provides the scenery and masked body color. Keep the car silhouette, horizon and headline readable at narrow and ultrawide crops. Visitors can try colors without opening a 3D viewer. The selected color carries into the cockpit concept on the same page.

Let visitors reach Download and the theme preview directly. Explain the garage, offline maps, voice and media in short dialogs. Theme controls compare Modern, Clean, Futuristic, Elegant, Simple and Sport by day or night. Preserve familiar instrument and dock positions. The sample speed, connectivity icons and clock illustrate a design. They do not read the visitor's car.

## Task pages

| Destination | What matters first | Recovery and privacy |
|---|---|---|
| `/garage` | Quick picks, local search, model year, optional trim, finishes, removable text badges and labeled previews | Use a dedicated model in its documented scope and a generic body style elsewhere. Keep browsing, variant and paint controls usable. Save and clear only in this browser |
| `/download` | Release status, target hardware and installation guidance | Show version and copyable SHA-256 for a published APK. When unavailable, keep setup guidance visible without a package link |
| `/signup` and `/login` | One email field, then the numeric code | Provide a correction path, resend delay and explicit failures. No unverified session or automatic authorization of a panel |
| `/account` | Identify the verified account and make sign-out easy to find | Return signed-out visitors to login. Remind users to sign out on shared screens and clear any separate local preview |
| `/scan` | Start camera, choose a QR image or paste a first-party invitation | Decode locally. Show the panel name and purpose before approval. A passenger request still awaits the driver. Offer cancel, retry and permission alternatives |

Keep the secondary pages lightweight. The scanner, account and garage have distinct loading states. Start the camera only when requested and stop it when the page is hidden, the scan completes or the visitor leaves. Avoid busy illustrations behind codes, email, error explanations or confirmation buttons.

## Parked evaluation download

An approved test build is a separate installation. Show its exact version, **Parked only** and Android minimum on Home. On Download, place the restriction before the button. Identify the package and size, display both SHA-256 digests and explain how to remove the app. Preserve access without an account. Keep stable installation advice and update settings off the evaluation panel. The public preview supports only a reviewed, version-specific GitHub link. The hosted site gives a verified stable release priority and shows no package if verification fails.

## Garage preview

A white **2016 Honda Civic X 1.8 Oriel** and a silver **2007 Suzuki Cultus** give visitors a fast starting point. Retain an unspecified trim and fuel system for the Cultus. Both year and variant choices matter in overlapping generations. A catalog match cannot establish the accuracy of a mesh or the right to use a manufacturer logo.

Label the three unapproved studies as work in progress. The local 2016–2018 Civic X study covers the 1.8 Oriel and unspecified trim. The local 2007 Cultus study covers unspecified trim only. The 2011 Corolla facelift study covers only the Pakistani XLi 1.3 VVT-i. For every other selection, show a [generic body-style preview](vehicle-catalog.md) such as “Generic hatchback preview”. Explain that the shape illustrates the body style and paint. Keep the selected vehicle identity separate from the artwork label in text and accessible descriptions. Recheck the label on changes to year, market, variant or saved selection.

Show **Paint finish**, **Wheel faces** and **Text badge** alongside color. A badge is a removable make or model label over the image or 3D model. It leaves the artwork description visible. Apply wheel finishes only to the reviewed face ranges of a matching asset. Keep the wheels original and explain the limitation when verification fails. **Revert appearance** keeps year and variant changes. **Save preview** keeps one selection in the current browser until cleared or replaced. Existing saves start with original finishes and no badge.

Use Three.js with physically based materials. Check the reflections of broad studio lights and narrow strips as the car rotates. Match the clear coat to the chosen paint finish. Preserve distinct tire and metal finishes, visibility through cabin glass and contact shadows under each wheel. Resolve metallic detail only when the pixel scale permits it. Keep glass, wheels and lights independent of the paint. Render only on change. Support orbit, zoom, reset, full screen where available and keyboard alternatives. Release graphics resources on exit. Load the selected GLB only after **3D view**. Preserve color choice across views and make it easy to return to the image. A fixed poster can show the original paint, so keep the active swatch visible. Browsers with unavailable graphics retain the poster. The [Android garage](../../specs/003-vehicle-garage/spec.md) separately requires live 3D under normal load on supported 2 GB panels.

## Visual and interaction review

Use **UI/UX Pro Max** alongside the [VELOX design system](design-system.md) for hierarchy, contrast, spacing, responsive behavior and interaction review. Apply the [accessibility checks](accessibility.md) to real screens.

- Use Space Grotesk for headings, Manrope for body copy and controls, and Syncopate for the wordmark. Keep the headline expressive and instructions plain. Load local font files.
- Use deep blue-black backgrounds, bright text and a saturated blue primary action. Reserve the lighter blue for emphasis and focus. Pair color with a name, shape, check or pressed state. Test contrast over the brightest hero crop.
- Use Motion for brief entrances and changes of theme caption. Honor reduced motion, including anchor scrolling. Focus, selection and status must remain clear with transitions disabled.
- Keep desktop navigation visible while space allows. At smaller widths, group navigation in the menu and retain direct access to scanning. Let panels scroll vertically, including when a keyboard is visible. Give short landscape screens room for the primary action.
- Follow a keyboard path from the skip link through every control. Verify dialog focus and return, visible form errors, large text, touch operation, denied camera and unavailable storage. Check 320, 390, 768, 1024 and 1440 pixel widths, plus 1024 × 600 and 1920 × 720 panels. Record any clipped action or horizontal page overflow.

Use `web/site/README.md` for configuration, deployment and test commands. Record physical compatibility and hosted-service verification separately from browser previews.
