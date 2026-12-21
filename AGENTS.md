# Working on ARIA

## Read first
- `docs/design-system.md`: the visual rules every change must follow.

## Build and ship
- Never build locally. Commit, push to `main`, and GitHub Actions builds.
- A normal commit builds **debug** and publishes a **prerelease**.
- A commit whose subject contains `[release]` builds the signed **release** and
  publishes it as latest. Do not add `[release]` unless asked.
- Asset names: `aria-debug.apk` (debug), `aria.apk` (release). Tag:
  `build-<run_id>`.
- Read the job log and fix compile errors before reporting a build.

## Code habits
- Arabic strings in the app are Arabic; code and comments are English.
- Keep one HTTP client (`HttpClients.base`) and one provider helper; do not add
  new `OkHttpClient.Builder()` calls.
- Every list that can change while visible needs a `key`.
- Prefer deleting dead code over hiding it.

## Release notes
- From version 1.3.93 onward, every public release description must be written
  in simple, formal Modern Standard Arabic that is easy for all users to
  understand. Explain the features and changes from the user's point of view.
- Do not use Egyptian dialect in release descriptions, and do not include any
  personal message or testing request addressed to Ahmed; the description is
  public and appears to everyone.
- The release workflow builds the description from the triggering commit:
  bullet lines in the commit body become the change list, or the subject's
  clauses if there are no body bullets. Write both accordingly.
