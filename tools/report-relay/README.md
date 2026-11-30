# Report relay

The launcher can send crash reports without the user doing anything. GitHub
does not allow anonymous issue creation, so the GitHub token lives in this tiny
Cloudflare Worker instead of the APK.

## One-time setup

1. Create a **fine-grained** GitHub token:
   - Settings → Developer settings → Fine-grained tokens → Generate new token.
   - Repository access: only `HOI4MMMaker/HOI5MMMakit`.
   - Permissions: **Issues → Read and write**.
2. Create a Worker:
   - <https://dash.cloudflare.com> → Workers & Pages → Create → Worker.
   - Paste `worker.js` and deploy.
3. Worker settings:
   - Variable `REPO` = `HOI4MMMaker/HOI5MMMakit`.
   - Secret `GITHUB_TOKEN` = the token from step 1.
   - Secret `APP_KEY` = a long random string (`openssl rand -hex 24`).
4. Put the values into the app and rebuild:
   - `app/src/main/res/values/strings_hoi4.xml`:
     - `hoi4_report_endpoint` = `https://<worker>.<account>.workers.dev`
     - `hoi4_report_key` = the same `APP_KEY`.

After that:

- A crash is uploaded on the next launcher start (at most once per hour and
  never twice for the same trace) and the worker opens the issue.
- The “Send error logs” button uploads immediately.
- If the endpoint is empty, the app falls back to a prefilled GitHub issue and
  the Android share sheet.

## Notes

- `APP_KEY` is embedded in the APK and only stops casual abuse; the token scope
  (issues on one repository) is the real limit.
- Logs contain the device model, Android version, launcher state and game
  logs — no account data. Issues are public.
- Free Workers plan is enough (100k requests/day).
