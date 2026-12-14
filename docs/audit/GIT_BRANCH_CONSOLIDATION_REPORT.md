# InviteMagic Git branch consolidation report

## Current IntelliJ workspace

| Directory | Branch and revision | State |
| --- | --- | --- |
| D:Projectsinvitemagic | fix/coordinated-disaster-recovery at c6a5adcfd09e9c3777b88eb6b280bffd1e5a9357 | Primary application checkout. Complete Task 11A and 11B baseline with the Task 11C source and reports in the working tree for owner review. |
| D:Projectsinvitemagic-release-11a | release/task-11a-baseline at 4189d0a9a75c8e83759a514d885f98df0acf90cc | Accepted Task 11A integration baseline. |
| D:Projectsinvitemagic-security-11b | fix/production-security-hardening at c6a5adcfd09e9c3777b88eb6b280bffd1e5a9357 | Accepted 25-path Task 11B commit. The independent Task 11C brief stays untracked here and was also preserved. |
| D:Projectsinvitemagic	argetelease-11cintegrated-source | Plain test copy under the primary checkout | Disposable verification source, MySQL instances, test artifacts and logs. Open the primary checkout for IntelliJ development. |

The integrated baseline contains payments and V001–V010, trusted proxy identity, the route-specific photograph upload contract, Content Security Policy and sensitive log redaction. Main and origin/main remain at b88c5503644d056e564ece8be273dcb059b8fd91, which already contains the Task 9 payment revision 1fa2a8f71da6b984c6245bd76f1b10e0bc5dfc82. The 11B commit is a direct child of the accepted 11A revision. Git comparison from integrated main through the 11C worktree found zero billing source or Flyway migration differences.

## Preservation and actual Git operations

Before writing Git refs, the inventory covered all three worktrees, the original 15 staged paths and index snapshot, three untracked audit reports, the additional 11C patch, all 26 security worktree changes, all 13 original recovery patch paths, the recovery brief, the Maven helper and the existing stash. Live origin heads agreed with the recorded remote refs. The updated 11C patch and recovery script hashes were recorded under the revised preservation scope.

The private directory C:UserspraveInviteMagic-preserve-752d78444fda49b6940ea2b7cd8608c7 contains 61 checked copies and the verified history bundle. The bundle preserves 50 advertised refs and worktree tips. Its SHA-256 is F242015233E48540F12528B9993C408DC26E4A93215F7768C2BCD2443349628E. The original stash remains at 1bbf516a2e009da719acb1639e5c1e8981401d43. The external inventory records exact file hashes and the original index and staged patch. Local overrides, ignored uploads, customer data and secrets stayed outside Git.

| Operation | Result |
| --- | --- |
| Create safety/pre-11c-primary on the original checkout and commit the 15 reviewed staged paths | aab0cccd5ae9f88f6a8008aa4a5bc12eeee818c8 |
| Commit the three original audit reports on the safety branch | cc2c397617f4f76425a0d9e4f335acc67e4d62b3 |
| Commit the exact Task 11B source, generated assets, tests and reports in the security checkout | c6a5adcfd09e9c3777b88eb6b280bffd1e5a9357 |
| Create fix/coordinated-disaster-recovery at c6a5adc and switch the primary checkout with git switch --no-overwrite-ignore | Primary checkout moved to the approved integrated baseline. refactor/production-hardening still points to 583585e9fc10ec3a98850541235d2f8dd907bd5c. |
| Apply the checked 13-path 11C patch and restore the supplied brief | Kept unstaged for owner review. Git normalized some text line endings during apply. The original bytes were restored from the verified copies before editing. |

The applied patch SHA-256 was 131A22E67D0FF1F30C0042BDDAC21BE29BB3E2BEF48402950C1AAE6472337886. The recovered scripts/recovery/recovery.mjs matched its original SHA-256 4E7D200B7272987381BE74CFE587EF0F630B4D5420C3526319E8C77E68524A6F before further work. The preserved Maven helper SHA-256 is E2B21C0255B02E396F28966869890D70837BFB3104AE31CD6B194E304EEF00E6. Its isolated test copy uses fresh directories and omits the original clean invocation. No Maven clean ran during consolidation.

## Owner review and integration sequence

Use a local diff and inventory to review 11C from the primary checkout.

~~~powershell
Set-Location D:/Projects/invitemagic
git status --short --branch
git log --first-parent --oneline --max-count=5
git diff --check
git diff -- docs/audit/09_REMEDIATION_BACKLOG.md
git ls-files --others --exclude-standard
git diff --exit-code b88c5503644d056e564ece8be273dcb059b8fd91 -- src/main/resources/db/migration src/main/java/com/invitemagic/billing
~~~

After owner review, the following commands stage the proposed 11C scope and display it for approval. The historical `docs/audit/11C_RECOVERY_CHANGESET.patch` is already protected by the external backup and stays outside this commit.

```powershell
git add -- scripts/recovery docs/INVITEMAGIC_BACKUP_RESTORE_RUNBOOK.md docs/audit/09_REMEDIATION_BACKLOG.md docs/audit/11C_DISASTER_RECOVERY_REPORT.md docs/audit/GIT_BRANCH_CONSOLIDATION_REPORT.md docs/audit/INVITEMAGIC_TASK_11C_DISASTER_RECOVERY.md
git diff --cached --check
git diff --cached --name-status
```

An approved 11C commit can then be submitted from `fix/coordinated-disaster-recovery` to protected `main` in one pull request. Its ancestry carries the 11A and 11B commits. Keep the standalone safety branch local and separate.

Retain the 11C, 11B, 11A, primary safety and original audit refs through review. Retain branches with unique fixes or open pull requests, including fix/preview-performance-backup and unintegrated CI or dependency changes. Earlier merged feature branches are eventual cleanup candidates once their exact heads are proven ancestors of the accepted release and any open review has closed. The standalone payment branch is one candidate because its recorded implementation revision is already in main. Check its current tip before removal. All refs, stashes and worktrees were retained. The final 11C commit and remote integration are pending owner review.

[Task 11C restore and test evidence](11C_DISASTER_RECOVERY_REPORT.md)
