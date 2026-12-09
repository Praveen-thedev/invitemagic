# InviteMagic template catalog recovery and initialization

9 December 2026 · Spring Boot 4.1.2 · MySQL 8.4.11 · Flyway 12.4.0 · React and Vite

The release restores Botanical and Royal Maroon under their existing codes and provides a reviewed seed for the eight supported cards. The complete catalog was installed on disposable MySQL with the packaged application. The existing local database was inspected read-only. Installing its five missing premium records remains subject to owner approval.

## Root cause and before-and-after inventory

The local `templates` table had three active records. `BOTANICAL` was missing from the static renderer's resource map and had no bundled artwork. `ROYAL_MAROON` pointed to an absent SVG. The startup validator hid both. The five Task 6 card SVGs, thumbnails and paired cinematic packages were already bundled, but their database rows had never been installed. Task 8's photo and settings tables already exist locally. Studio derives controls from the bundled capability manifest after selecting a compatible card and, for card-and-film output, the matching cinematic code and version. Schema migration alone supplies no catalog rows.

| Code and display name | Local record before | SVG and previews before | After installation on a fresh or matching active catalog | Cinematic v1 | Personalization |
|---|---|---|---|---|---|
| `ROYAL_GOLD` · Royal Gold Wedding | ID 1, active, 22 references | `royal-gold.svg`, generated previews | Same code and artwork, existing ID and references retained | Independent static card | Standard controls |
| `BOTANICAL` · Modern Botanical Wedding | ID 3, active, zero references | No file, resource mapping or preview | `botanical.svg`, English/Hindi generated previews, existing row usable | Independent static card | Standard controls |
| `ROYAL_MAROON` · Royal Maroon Wedding | ID 2, active, zero references | Mapping present, file and preview missing | `royal-maroon.svg`, English/Hindi generated previews, existing row usable | Independent static card | Standard controls |
| `ROYAL_PALACE_CARD` · Royal Palace | Missing | `royal-palace.svg`, two bundled thumbnails, no public preview without row | Active when inserted, existing SVG and thumbnails shown | `ROYAL_PALACE_01` | Standard controls |
| `FLORAL_ROMANCE_CARD` · Floral Romance | Missing | `floral-romance.svg`, two bundled thumbnails, no public preview without row | Active when inserted, existing SVG and thumbnails shown | `FLORAL_ROMANCE_01` | Lavender garden, Lettering, auto/custom monogram, two family lines, private square couple portrait |
| `DIVINE_HERITAGE_CARD` · Divine Heritage | Missing | `divine-heritage.svg`, two bundled thumbnails, no public preview without row | Active when inserted, existing SVG and thumbnails shown | `DIVINE_HERITAGE_01` | Standard controls |
| `BLACK_GOLD_CARD` · Black & Gold | Missing | `black-gold.svg`, two bundled thumbnails, no public preview without row | Active when inserted, existing SVG and thumbnails shown | `BLACK_GOLD_01` | Midnight copper, Lettering, auto/custom monogram and two family lines |
| `MODERN_ELEGANCE_CARD` · Modern Elegance | Missing | `modern-elegance.svg`, two bundled thumbnails, no public preview without row | Active when inserted, existing SVG and thumbnails shown | `MODERN_ELEGANCE_01` | Standard controls |
| `FLORAL_PASTEL` · Historical allowlist placeholder | No local record or invitation reference | Allowlisted path had no file or release catalog entry | Retained as an unavailable historical code. The intended supported romantic family is Floral Romance. | None | None |

The expected after-state for the inspected local rows is eight active cards once the five inserts are approved. The seed honors previously disabled records on other installations. Static cards have no suggested cinematic pairing. Studio's separate film chooser remains available when explicitly using a supported combined format. [Read-only inventory](../target/template-recovery/local-before.txt) · [Premium family manifest](../src/main/resources/templates/premium-families.json) · [Personalization manifest](../src/main/resources/personalization/designs-v1.json)

## Artwork and sample previews

- **Botanical** uses warm ivory paper, two asymmetric groups of olive and sage leaves, a fine border, and dark green text. The venue has a narrower text region to keep long lines clear of the foliage. [SVG](../src/main/resources/templates/wedding/botanical.svg) · [English PNG](samples/template-catalog/botanical-en.png) · [Hindi and mixed-script PNG](samples/template-catalog/botanical-hi.png)
- **Royal Maroon** uses a layered scalloped arch, a low-contrast brocade surround, hanging lamps, and gold and ivory lettering. [SVG](../src/main/resources/templates/wedding/royal-maroon.svg) · [English PNG](samples/template-catalog/royal-maroon-en.png) · [Hindi and mixed-script PNG](samples/template-catalog/royal-maroon-hi.png)

Both are original 1080 × 1350 SVGs with local vector ornaments and the application's wedding placeholders. They use the existing Lora and Noto Sans Devanagari shaping path, with bounded multiline names and venue/city slots. Batik receives outlines for both writing systems. Secondary text measures 6.03:1 against Botanical's darker paper stop and 9.42:1 against the Royal Maroon inset. The SVGs use no script, foreign objects, embedded raster artwork or remote resources. I rendered and inspected all four PNGs with fictional details. The existing Royal Gold and five premium SVGs were preserved. The open-source fonts retain their bundled license notices. [Wedding SVG resources](../src/main/resources/templates/wedding/) · [Existing premium thumbnails](../src/main/resources/templates/thumbnails/) · [Artwork and font notices](../src/main/resources/cinematic/LICENSES.md)

## Database changes and initialization

`SHOW CREATE TABLE templates` confirmed an auto-increment `id`, uniquely indexed `template_code`, `template_name`, `category`, and `active`. Invitations reference the numeric ID. The table has no resource path, description, premium tier or price columns. Resources resolve from the application allowlist and premium manifest. Premium family metadata stays in that manifest. The recovered static descriptions and default names are localized in React, with customized database names preserved. No schema or pricing columns were added.

The seed inserts missing canonical codes and leaves existing IDs, names, categories, relationships, and activation flags intact. An existence predicate skips existing codes and the unique index protects concurrent inserts. The duplicate-key fallback intentionally preserves the existing row. The installer validates required artwork, previews, cinematic variants and capability configuration, checks the selected database and server UUID, and executes the seed in a transaction. It verifies the exact code inventory before committing. The operator can use `verify` without a database or `inspect` for a read-only inventory. A code spelled differently in a case-insensitive catalog requires review, because the installer preserves the existing row and rejects incomplete exact-code inventory. [SQL seed](sql/INVITEMAGIC_TEMPLATE_CATALOG_SEED.sql) · [Installer](../scripts/InstallTemplateCatalog.java)

## Runtime validation

- The template entity/repository owns database identity and selection. The reader inventories codes separately from active rows, so an inactive record remains an intentional administrative choice. The service and preview path share an availability check and omit or reject active cards with broken assets. Startup logs name missing catalog codes or the invalid resource. The existing strict startup option can reject active broken designs during a deployment check. [Catalog service](../src/main/java/com/invitemagic/template/TemplateService.java) · [Validator](../src/main/java/com/invitemagic/template/TemplateCatalogValidator.java)
- Resource validation checks allowlisted paths, required wedding placeholders, and real Batik output in English and Hindi. Premium validation checks distinct card, artwork and package identities, paired cinematic names and revisions, and decodable, bounded PNG thumbnails. Unsupported personalization associations are withheld from Studio. A corrupt cinematic registry or invalid manifest inventory remains a release/startup error to protect pinned render jobs. [Resource verification](../src/main/java/com/invitemagic/template/TemplateCatalogResources.java) · [Premium checks](../src/main/java/com/invitemagic/cinematic/PremiumFamilies.java)
- All five existing v1 manifests reuse the cinema registry. The registry verifies bilingual names, portrait canvas, five scene kinds, referenced SVGs and ceremony mappings, asset paths and bundled fonts. Royal Palace contains seven scene SVGs; each of the other four packages contains thirteen. The premium collection tests exercise each family and both languages. Real encoder tests cover H.264 in silent mode and with the existing Palace Dusk soundtrack. Registry previews use 576 × 1024; finished MP4 uses 1080 × 1920. [Cinematic registry](../src/main/java/com/invitemagic/cinematic/CinematicTemplateRegistry.java) · [Music license](../src/main/resources/cinematic/music/LICENSES.md)

## PowerShell installation and verification

Run from the reviewed release. Build the SPA and backend before catalog activation so the catalog and assets stay paired. The existing app can continue using its current MySQL datasource and private storage settings.

```powershell
Set-Location D:\Projects\invitemagic
Push-Location frontend
try {
    npm.cmd run build:backend
    if ($LASTEXITCODE -ne 0) { throw 'Frontend build failed' }
} finally { Pop-Location }

.\mvnw.cmd -B -DskipTests package dependency:build-classpath '-Dmdep.outputFile=target/template-catalog-classpath.txt'
if ($LASTEXITCODE -ne 0) { throw 'Backend build failed' }
$catalogCp = 'target/classes;' + (Get-Content target/template-catalog-classpath.txt -Raw).Trim()
$catalogUrl = 'jdbc:mysql://127.0.0.1:3306/invitemagic?serverTimezone=UTC'
java '-Djava.awt.headless=true' "-Dcatalog.jdbc.url=$catalogUrl" --class-path $catalogCp scripts/InstallTemplateCatalog.java inspect
if ($LASTEXITCODE -ne 0) { throw 'Catalog inspection failed' }
```

For this local URL the installer can use ignored local configuration, or `INVITEMAGIC_DB_USERNAME` and `INVITEMAGIC_DB_PASSWORD` supplied in the environment. Use an approved account with read access and the catalog write permissions needed by the seed. Record the approved database and UUID from the inventory, the pre-change catalog rows, and the release artifact. Verify the database/asset checkpoint before the approved write.

Run the following block only after approval for the local catalog seed. The command is repeatable. Preserve the inventory so the newly inserted IDs can be identified if a rollback is required.

```powershell
$catalogUuid = Read-Host 'Enter the server UUID from the approved inventory'
java '-Djava.awt.headless=true' "-Dcatalog.jdbc.url=$catalogUrl" '-Dcatalog.expected.database=invitemagic' "-Dcatalog.expected.uuid=$catalogUuid" --class-path $catalogCp scripts/InstallTemplateCatalog.java apply
if ($LASTEXITCODE -ne 0) { throw 'Catalog installation failed' }
java '-Djava.awt.headless=true' "-Dcatalog.jdbc.url=$catalogUrl" --class-path $catalogCp scripts/InstallTemplateCatalog.java inspect
if ($LASTEXITCODE -ne 0) { throw 'Catalog verification failed' }
```

Where a DBA executes standalone SQL, first run `InstallTemplateCatalog.java verify` using the same classpath. Select the same verified target in the MySQL client, review `SHOW CREATE TABLE templates`, and execute `source D:/Projects/invitemagic/docs/sql/INVITEMAGIC_TEMPLATE_CATALOG_SEED.sql` within a transaction. Inspect the rows and commit only if the intended entries and existing row identities match. The SQL file itself has no datasource selection or resource checks.

Restart InviteMagic with the rebuilt application and existing roots. Keep Flyway disabled for the unadopted local database and Hibernate set to validation. To start a local instance with video using the existing launcher, stop the previous local process using its normal launcher first.

```powershell
$env:SPRING_FLYWAY_ENABLED = 'false'
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\scripts\dev\start-video.ps1 `
    -FfmpegPath (Get-Command ffmpeg.exe).Source -FfprobePath (Get-Command ffprobe.exe).Source
```

From another PowerShell session on the default local port, check the exact catalog and both preview languages. The HTTPS deployment uses its approved origin instead.

```powershell
$origin = 'http://127.0.0.1:8080'
$catalog = Invoke-RestMethod "$origin/api/v1/templates"
$catalog | Select-Object templateCode,templateName,category
$expectedCodes = @(
    'ROYAL_GOLD','BOTANICAL','ROYAL_MAROON','FLORAL_ROMANCE_CARD',
    'BLACK_GOLD_CARD','ROYAL_PALACE_CARD','DIVINE_HERITAGE_CARD','MODERN_ELEGANCE_CARD'
)
$missing = @($expectedCodes | Where-Object { $_ -cnotin $catalog.templateCode })
if ($missing.Count -gt 0) { throw "Expected active cards are missing ($($missing -join ', '))" }
foreach ($code in $expectedCodes) {
    foreach ($language in 'en','hi') {
        $preview = Invoke-WebRequest -UseBasicParsing "$origin/api/v1/templates/$code/preview?language=$language"
        if ($preview.StatusCode -ne 200 -or $preview.Headers['Content-Type'] -notmatch 'image/png') {
            throw "Preview failed for $code in $language"
        }
    }
}
```

The FFmpeg benchmark uses synthetic data and needs no datasource. Run it separately to regenerate each family's silent English and soundtracked Hindi samples.

```powershell
$env:INVITEMAGIC_VIDEO_TEST_FFMPEG = (Get-Command ffmpeg.exe).Source
$env:INVITEMAGIC_VIDEO_TEST_FFPROBE = (Get-Command ffprobe.exe).Source
$mediaSamples = Join-Path (Resolve-Path .).Path 'target/catalog-media-samples'
.\mvnw.cmd -B '-Dtest=PremiumCollectionTests#encodesAndFullyDecodesSelectedCollectionSamples' "-Dpremium.samples=$mediaSamples" '-Dpremium.languages=en,hi' test
```

## Flyway strategy

The active schema migration inventory ends at `V009__studio_personalization.sql`. The next available Flyway version is V010. This recovery consumes no migration version. The historical manual V010 is the guest schema and is outside Flyway's active location.

- **Fresh environment.** Use approved Flyway 12.4.0 to run V001–V009 on empty MySQL. Validate checksums, confirm the second migrate is a no-op, then run the verified catalog installer in the same deployment workflow. Keep runtime Flyway disabled for production.
- **Properly adopted environment.** Validate Flyway history and run approved pending migrations before the same installer. Preserve existing template rows. The seed can be released when the compatible assets are ready and can be rerun independently of schema history.
- **Current local environment.** The catalog step requires only the audited `templates` schema and the verified release assets. It does not create Flyway history. The missing V008 microsite composite FK/index still needs separate reconciliation, an exact V009 comparison and owner approval before an explicit baseline at 9. No schema change or baseline was performed during catalog recovery. [Flyway adoption assessment](INVITEMAGIC_FLYWAY_ADOPTION_FIX_REPORT.md) · [Deployment runbook](INVITEMAGIC_DEPLOYMENT_RUNBOOK.md)

Running the seed as a release step keeps the asset gate meaningful. A versioned SQL migration would execute based on database state even if the app artifact or required images were absent.

## UI verification

1. Open **The collection** at `/templates`. Verify all eight active cards with thumbnails. Use **App language → हिन्दी** and verify localized design names and search. Open **Modern Botanical Wedding** or **Royal Maroon Wedding**, change **Invitation language** on the detail page, then select **Make it yours** to start the static invitation form.
2. Open **Floral Romance → Open in Invitation Studio**. Sign in, select **Create a draft**, choose **Card and video**, and verify **Floral Romance** is selected for both the card and cinematic v1 design. Enter wedding details, then advance to **Personalize**. Accept photo consent, select **Choose couple photo**, and click **Upload private photo**. Check the square crop and position/zoom controls. Select **Lavender garden**, choose **Lettering**, and choose automatic or custom initials. Enter the two family lines. Go to **Review**, select **Prepare private preview**, then generate and download the PNG, PDF and MP4.
3. Open **Black & Gold → Open in Invitation Studio**, create a draft and verify the paired **Black & Gold** cinematic v1 design. In **Personalize**, verify **Midnight copper**, Lettering, automatic/custom initials, and both family lines. Photo upload is absent. In combined format, selecting a different cinematic variant removes the curated controls until the matching pair is selected again. Verify private review and generation.
4. Open **Invitations**, select a previously issued invitation, and confirm its existing card and downloads. For video, open **Cinematic Studio**, load a finished film, and check playback. Combined generation supports silent output or a licensed track selected under **Background music** on the Studio **Personalize** step.

## Verification and remaining limitations

Verification uses synthetic data in native disposable MySQL 8.4.11 databases with separate asset, legacy and test roots. On the installed browser fixture, the catalog reported all eight active codes. The seed regression builds a fresh Flyway schema, adds a customized inactive template with an existing invitation reference, executes the seed twice and checks IDs, metadata, references and exact code coverage. A direct duplicate-code insert is rejected. The renderer regression covers the restored cards with long mixed-script text; the catalog integration checks real advertised previews and PNG/PDF files. The prior deployed customer files and database were never used in generation tests.

| Check | Result |
|---|---|
| Fresh MySQL and full Maven verify | All nine Flyway migrations and the Boot startup test passed. Maven reported 181 passed, three skipped and zero failures. The skipped cases cover two Windows unprivileged symlink assumptions and the opt-in premium media benchmark, run separately below. [Backend log](../target/template-recovery-final-verify.log) |
| React build and tests | `npm.cmd run build:backend` rebuilt the deployed static assets. TypeScript and ESLint passed. Vitest passed all 49 tests. |
| Catalog initialization | The resource-gated installer inserted the expected eight active codes on the disposable fixture. The SQL repeat and existing-reference regression tests passed. The repeated local read-only catalog, schema summary and asset-reference inventory matched the initial output. |
| Chromium against packaged Spring Boot | All 10 scenarios passed. The complete-catalog scenario checked the exact eight codes, both localized catalog views and thumbnails, and selected both restored cards and loaded their Hindi detail previews. Floral Romance exercised auto/custom monograms and square photo crop. Black & Gold exercised both monogram modes and both family lines, generated PNG/PDF/MP4, and rejected a photo upload. [Packaged browser log](../target/template-recovery-release/playwright-spring.log) |
| Chromium against Vite and real Spring Boot | All four scenarios passed, covering existing invitation ownership and downloads, guests, sharing, RSVP, localized routes and cinematic navigation. After catalog installation, the synthetic owned-invitation check also verified preservation of saved text, shares and PNG/PDF hashes across the fixture's schedule edits. [Vite browser log](../target/template-recovery-release/playwright-vite.log) |
| FFmpeg and FFprobe acceptance | All ten films encoded and decoded completely across the five premium packages. English samples were silent. Hindi samples used Palace Dusk with AAC. All were 1080 × 1920 H.264 at 30 fps, with 687 or 690 decoded frames. [Media acceptance log](../target/template-recovery-release/cinematic-acceptance.log) · [Local MP4 and FFprobe evidence](../target/template-recovery-release/cinematic-samples/) |

The local app still needs the approved seed and a restart with the reviewed artifacts. The actual customer database and asset restore was outside this catalog task's write scope. The browser and backend fixtures are the evidence for feature behavior. The Vite build reports the existing runtime font routes and a bundle-size warning.

## Rollback

- Roll back code to the previous known compatible release if a startup or preview check fails. Deploy matching Java, frontend and artwork together. Preserve the existing asset roots, original invitation files, new immutable files, and database template IDs.
- The pre/post seed inventories identify the exact added template rows. If new designs must be withdrawn, review references and deactivate only the relevant added entries after approval. Keep rows used by an invitation, draft or publication and retain the corresponding assets. Preserve any administrator's existing activation choices. A binary that does not bundle the two restored SVGs cannot regenerate those cards, so pause edits that depend on them until a compatible release is available.
- Preserve V009 settings, private couple photos, active publications and film snapshots. Before reverting to a pre-Task-8 binary, hold schema-2 jobs and pause editing personalized cards. Restore a matched database and asset checkpoint only as an approved recovery when needed. No historical Flyway rows, migration files, customer records or generated media are removed by the seed or this rollback plan.
