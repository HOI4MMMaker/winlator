# Crash reports

The launcher sends crash reports without asking the user to log in.

1. On an uncaught exception, `Hoi4Crash` writes `files/crash/last-crash.txt`.
2. On the next start (at most once per hour, never twice for the same trace),
   or when the user taps “Send error logs”, the app posts a small report to a
   public ntfy topic (`https://ntfy.sh`, topic in `strings_hoi4.xml`).
3. `.github/workflows/reports.yml` in the release repository polls the topic
   every 5 minutes and opens an issue with the repository token.

No GitHub credential is stored in the APK. The ntfy topic is random and only
embedded in the app; the reports become public issues anyway.

## Setup

The workflow lives in `HOI4MMMaker/HOI5MMMakit` at
`.github/workflows/reports.yml` (source: `tools/report-relay/reports.yml`).
It uses the default `GITHUB_TOKEN` with `issues: write` and one repository
secret, `NTFY_TOPIC` — the same random topic as in the app. No GitHub
credential is stored in the APK. The repository needs the `crash-report` label.

Values in `app/src/main/res/values/strings_hoi4.xml`:

- `hoi4_report_endpoint` — `https://ntfy.sh`
- `hoi4_report_topic` — the random topic
- `hoi4_report_key` — unused, kept for a future relay

## Notes

- ntfy keeps messages for 12 hours; the workflow dedups by `Report-ID`.
- The message is capped at 3.9 KB (ntfy rejects anything over 4 KB).
- Reports contain the device model, Android version, launcher state, the last
  crash and the tail of `error.log` — no account data.
- A crash uploads automatically on the next start; the user can also send the
  report manually from Settings.
