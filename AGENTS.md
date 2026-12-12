# Working on Watchera

## Read first
- `docs/design-system.md`: the visual rules every change must follow.

## Build and ship
- Never build locally. Commit, push to `main`, and GitHub Actions builds.
- A normal commit builds **debug** and publishes a **prerelease**.
- A commit whose subject contains `[release]` builds the signed **release** and
  publishes it as latest. Do not add `[release]` unless asked.
- Asset names: `wacher-debug.apk` (debug), `wacher.apk` (release). Tag:
  `build-<run_id>`.
- Read the job log and fix compile errors before reporting a build.

## Code habits
- Arabic strings in the app are Arabic; code and comments are English.
- Keep one HTTP client (`HttpClients.base`) and one provider helper; do not add
  new `OkHttpClient.Builder()` calls.
- Every list that can change while visible needs a `key`.
- Prefer deleting dead code over hiding it.
