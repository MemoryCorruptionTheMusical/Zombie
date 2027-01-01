# BigBrother log submission

`Submit Logs.cmd` / `submit.jar` is the desktop sender for completed BigBrother sessions. Manual use shows a review dialog and sends only after explicit approval. For personally enrolled testers, the BigBrother observer can use the same packaged sender headlessly after a session ends. Shared distribution configs never upload automatically.

## Personal tester configuration (recommended)

Use the BigBrother Console's **Testers → Invite tester** flow. After the tester chooses a portal password, their one-page portal offers **Download delivery.json**.

Place that private `delivery.json` beside `Submit Logs.cmd`, replacing any shared file. It looks like:

```json
{
  "endpoint": "https://console.example.com/api/submit",
  "uploadToken": "bb_up_…",
  "alphaKey": "tst_…",
  "build": "alpha-777",
  "label": "tester-username",
  "autoUpload": true
}
```

The token is personal and bound by the console to the Alpha identity in this file. Both are generated on the server and normally never need to be read or copied by the tester. `"autoUpload": true` is explicit consent to send each completed session without opening a dialog. It is present only in new console-issued personal configs; older personal files without it remain manual, as do shared configs. Installing the auto-enabled file or setting the flag to `false` is the tester's control over automatic delivery.

### What happens after a session

The BigBrother observer runs separately from the game host. After the host has exited and its native JSONL, human `.log` and `.report.txt` have been flushed and closed, the observer checks `delivery.json` in its working/install directory.

For a personal config with `autoUpload: true`:

1. It starts `submit.jar --auto <session-jsonl> <delivery-json>` in a short-lived background JVM. Gameplay is never blocked by network I/O.
2. The worker encodes the native JSONL and any available companion files, authenticates as that tester, and uses the normal `/api/submit` protocol.
3. Progress is written next to the session as `<session-stem>.upload.json`: `uploading`, `uploaded`, `duplicate`, `retrying`, `deferred` or `rejected`, with attempt, receipt and a bounded error message when relevant. The file never contains the upload token or Alpha key.
4. Connection failures and retryable server failures are retried with bounded exponential backoff. Daily quota (`429`) is recorded as `deferred` rather than spinning for hours.
5. On a later Zombie launch, the new observer scans its `bigbrother-logs` directory for unfinished markers and resumes them. The sender lock prevents two workers from deliberately processing one session at once; server-side content deduplication is the idempotency backstop.

The console deduplicates a resend, so a network failure after server acceptance may produce a new receipt with `duplicate: true` but does not create a second report. A revoked credential is `rejected`, a quota rejection is `deferred`, and a permanently invalid session/config is not repeatedly retried automatically. The original artifacts stay on disk regardless. Inspect the upload sidecar, or run `Submit Logs.cmd` manually after correcting the problem.

Automatic mode accepts only personal configs. A shared release config, a personal file without `autoUpload: true`, or an absent file causes no automatic network activity.

### Manual submission with the personal file

Running `Submit Logs.cmd` with a personal file:

- uses that endpoint and bound individual credential automatically;
- hides the upload-token, Alpha-key, local-alias and individual-token fields;
- keeps the normal session picker, companion-file options and final review;
- shows `Personal enrolled tester` as the identity.

Manual mode still works when `autoUpload` is `true` or `false`, so a tester can resend an old session immediately without waiting for a later launch.

If the config is lost, the tester signs in to their portal and chooses **Issue a new tester config**. The old upload token stops working; their account, Alpha identity and retained reports stay linked.

The file is private because it contains a write-only upload credential. Do not include it in public distributions or post it in support channels.

## Shared distribution configuration

For public builds without per-tester invitations, release packaging may provide a validated shared `delivery.json`:

```json
{
  "endpoint": "https://console.example.com/api/submit",
  "sharedToken": "bb_up_…",
  "build": "alpha-777"
}
```

Shared tokens are intentionally extractable from distributed software and spend one shared quota. The submitter still offers the older optional Alpha-key/local-alias flow unless the user enables **Use an individual upload token** and enters a separately issued token and key.

`java -cp "submit.jar;lib/gson-2.13.2.jar" Delivery source.json dist/Zombie/delivery.json` validates and canonicalizes shared settings for packaging. It refuses a personal config so a tester-specific credential cannot accidentally be staged as a shared release default.

## Wire payload

Both modes send base64-encoded artifacts to the HTTPS `/api/submit` endpoint with `Authorization: Bearer` and the same fields as RC5.3: `filename`, `alphaKey`, `build`, `json_b64` and optional `text_b64` / `summary_b64`. The console returns receipt `201` for new content, `200` for a duplicate, and the documented error codes for invalid identity, quota, size or authentication. HTTP is accepted only for loopback test consoles.
