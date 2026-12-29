# FIXER Parallel Preview Architecture

## Non-negotiable environment boundaries

- Production Android source and the current production Render API remain unchanged during preview work.
- `safety/fixer-production-snapshot-2026-12-29` is the Git source snapshot at the pre-preview commit.
- `preview/fixer-isolated-foundation` is the only branch for preview changes.
- Preview API: `https://fixer-preview-api.onrender.com` (Render service `srv-dcpjhv4s728c73cdedf0`, live, manual deploy only).
- Browser preview: `https://fixer-preview.onrender.com` (Render static site `srv-dcpjiot9fdbs73c1naag`, live, manual deploy only).
- Preview API health endpoint has returned HTTP 200 from Render health checks; its separate Neon schema was initialized successfully.
- Preview database: separate Neon project `fixer-preview-isolated`, branch `preview`, database `fixer_preview`.
- Production databases remain the two existing Neon projects and are not connected to the preview service.
- No APK/AAB is to be built, uploaded, or committed during preview development.
- The Android compile workflow is intentionally absent from this preview branch. Backend tests may run in CI; APK compilation is deferred until final acceptance.

## Service map

```text
GitHub
  main / feature/fixer-backend-foundation
      -> production source (frozen for this work)

  safety/fixer-production-snapshot-2026-12-29
      -> immutable-by-convention source recovery point

  preview/fixer-isolated-foundation
      -> all new preview code and checkpoint commits
          |
          +--> Render fixer-preview-api (manual deploy only)
          |       |
          |       +--> Neon fixer-preview-isolated / preview
          |
          +--> Render FIXER web preview (to be added)
          |
          +--> automated backend tests (no APK artifacts)
```

## Checkpoint sequence

1. **Safety and isolation** — snapshot source and production databases; verify environment boundaries and secret handling.
2. **Preview shell** — responsive browser preview for the app's screens, navigation, and states; no native build.
3. **API foundation** — auth, account lifecycle, profile, privacy, and session tests against preview database.
4. **Messaging foundation** — search, conversations, message lifecycle, reactions, delivery/read states, archive/block/report.
5. **Reliability foundation** — low-connectivity queue behavior, reconnect handling, retention, and multi-instance strategy.
6. **Notifications and security** — push provider integration, device security, encryption design, deletion, and backup/restore.
7. **Acceptance gate** — automated tests, browser preview review, backend health and failure tests, and compatibility review.
8. **Final native build** — only after all acceptance gates pass; one local Termux build, with APK saved to the phone's Download folder and never committed to GitHub.

## Checkpoint discipline

For each checkpoint:
- Inspect the relevant files and current behavior first.
- Change one bounded foundation at a time.
- Add or update automated tests.
- Run the relevant tests and inspect the results.
- Commit and push the checkpoint to the preview branch only.
- Do not start the next checkpoint while the current one has a failing verification.
- Do not claim a feature is complete unless its behavior is verified.

## Known hosting limitation

The existing production API and the preview API are on Render's Free plan. Free web services can sleep when idle and cold-start on the next request. This cannot be eliminated with application code alone on the Free plan. The preview and production services must be tested for cold-start and database-resume behavior; no paid service is required for the development workflow.

## Current safety baseline

- Production Render API is left untouched, with auto-deploy disabled.
- Production Render secret values were not read or copied. Only environment-variable names were audited.
- The GitHub repository is currently public; no secret or key files were found in the tracked path inventory. `.env` and signing-key files are ignored. Repository visibility could not be changed with the available GitHub connection.
- Neon Free does not support protected branches; the attempt was rejected by the plan. Manual snapshots remain available.
- Production Neon data has manual safety snapshots dated 2026-12-29.
- Preview database is newly provisioned and starts empty.
- Preview API has its own database and a separate JWT signing secret.

## Remaining account-level security actions

- The repository visibility is currently public. The connected GitHub integration can read repository settings but cannot change visibility; switch it to Private in GitHub repository Settings before putting any proprietary code or future secrets in the repository.
- Three historical FIXER-debug-apk Actions artifacts were found. The current integration cannot delete artifacts. Their listed automatic expiry dates are 2027-01-04 and 2027-01-09. Delete them from the GitHub Actions artifacts page if immediate removal is required.
- Neon Free rejected branch protection. The two manual production snapshots were verified in the snapshot lists; keep them until an independent backup policy is established.
