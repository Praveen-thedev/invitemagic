# Redundancy, dead code and dependency review

Removal decisions consider Java call sites, Spring and Jackson conventions, JPA, migration discovery, frontend imports, scripts and immutable assets. The tracked repository is the reference for local callers. External consumers and private operator scripts require separate confirmation.

| Candidate | Classification | Evidence and expected savings |
| --- | --- | --- |
| Second active-catalog lookup in standard thumbnail fallback | Confirmed safe to remove | Both calls resolve the identical code. Preserve one live lookup per request. Saves one catalog repository path per successful fallback, including warm hits. IM-A03. |
| One-argument `TemplatePreviewService.privatePreview` | Requires further investigation | All repository production calls use the two-argument overload. The convenience method is Java-public. Confirm downstream use before removing it. Savings would be one method and no dependency bytes. |
| Root `package.json` and root lock | Requires further investigation | Root declares only a TypeScript dev dependency, distinct from frontend tooling. The OSV CI scanner explicitly consumes the root lock. Confirm any root IDE/tool workflows and update dependency CI first. No serving bundle savings. |
| Spring Boot DevTools runtime optional dependency | Requires further investigation | Explicit in POM and omitted from the repackaged production JAR by the Boot plugin. Removing it would change development restart behavior and yield no production JAR improvement. |
| `frontend/legacy` | Must retain for this pass | Build publisher deliberately preserves the archived prototype and frontend docs link to it. Removing it would save tracked bytes only and can change the next publish. |
| Spring-served static JS/CSS/HTML | Must retain | Spring routes forward to the static entry point and production JAR contains the committed artifacts. Nginx uses separately built Vite output. Remove duplication only after changing and verifying artifact assembly. |
| Manual SQL archive, reference catalog scripts, previous reports | Must retain | Manual scripts are outside the active Flyway location and support explicit legacy adoption/tests. Catalog SQL and historical docs are operational input, including checksum/restore instructions. |
| Cinematic artwork, manifests, fonts, WAV, thumbnails | Must retain | Loaded by classpath and versioned registries. Accepted snapshots pin versions/digests. The 1.54 MB soundtrack and bundled OFL fonts affect shipping size, but removal would break historical inputs or typography. |
| Bounded JSON parser variants and DTO pairs | Requires further investigation | Some validation is structurally similar. Signatures, raw bytes, response semantics and compatibility differ. Extract only proven identical operations with contract tests. |
| i18n strings without static references | Requires further investigation | Template literal keys, locale bundles and backend error maps are runtime references. No entries were deemed safe to delete. |

## Dependency conclusions

Maven resolves 169 artifacts across scopes, 131 marked compile/runtime by the tree. Spring Boot manages core versions. Both Batik artifacts are directly used, with transcoder and codec integration distinct. PDFBox produces PDFs, Commons CSV handles guest import, and Flyway/MySQL plus Connector/J serve independent migration and JDBC roles. No production dependency has been approved for removal.

Frontend declares four runtime and 16 dev dependencies. The frontend lock has 264 non-root resolved entries, 11 marked non-dev. Root lock is independent. Nginx's final stage copies only `dist`. Preserve lockfiles and the TypeScript/Vite inspection pipeline. Current licence obligations for original artwork, Lora, Noto Sans Devanagari and music are documented next to the assets. Obtain a component and FFmpeg image licence/SBOM report at release. [Maven graph](../../target/audit-restart/maven-tree.txt) · [Asset licences](../../src/main/resources/cinematic/LICENSES.md) · [Dependency CI](../../.github/workflows/dependency-ci.yml)

This pass recommends no tracked file deletion. Dependency advisories need a fresh approved OSV/CI run. The local tree resolves successfully and is evidence of scope and versions, not an advisory clearance.
