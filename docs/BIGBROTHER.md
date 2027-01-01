# BigBrother

BigBrother is Zombie's independent observation system. Each Zombie host starts its own observer JVM, which records what the host, its target instances, scripts and child processes do. Because the observer is a separate process, it can finalize a session and leave an obituary even when the host exits unexpectedly.

## Output

By default a run writes into `bigbrother-logs/` relative to the host working directory:

- `session-<pid>-<id>.jsonl` — structured records intended for tools and retention;
- matching `.log` — condensed human-readable timeline;
- matching `.report.txt` — session summary when enabled.

The observer records its own PID and the host PID/start time. Core reports target creation and Block attachment. Script records include runtime and run identifiers; returned, thrown, stopped and explicit-exit outcomes are distinguished where they can be observed. Normal stdout/stderr, console messages and attributed target output can be retained. Process polling discovers direct children and known descendants, including ones that outlive the host.

## Configuration

Create an optional `bigbrother.json` beside the runtime. With no file the defaults below apply:

```json
{
  "delivery": "balanced",
  "queueCapacity": 512,
  "restartObserver": false,
  "humanLog": true,
  "enabled": true,
  "directory": "bigbrother-logs",
  "keepSuccessfulCompletions": true,
  "sessionReport": true,
  "summarySeconds": 5,
  "filters": [],
  "behavior": ["process"],
  "watchDirectories": [],
  "watchProperties": [],
  "observerBlocks": [],
  "retention": {}
}
```

Set `"enabled": false` to disable the observer for a run. `ZOMBIE_BB_EXIT_TRACE_DIR` overrides the output directory.

### Delivery

- `balanced` waits briefly when the bounded queue is full;
- `passive` drops immediately under saturation;
- `strict` waits while connected and can block a producer if the observer stalls.

Losses reported by the transport are counted. An abrupt observer death can still lose buffered records or truncate the final line. `restartObserver` requests one replacement observer after unexpected exit; it cannot recover records already lost.

### Retention and filtering

`filters` is an ordered list; first matching rule wins. Rules can match event name, runtime or instance, level, thread, class, method, Block, script, source, outcome or text patterns. Actions include keeping, discarding, hashing fields or summarizing repeats. `retention` supplies per-event defaults. Hashing preserves identity fields and replaces other top-level values with deterministic SHA-256 digests. Digests support comparison, not secrecy: small-domain values can be guessed.

Human-log exception condensation is configurable through `humanExceptionFilters`. Display condensation never rewrites stored JSONL.

### Behaviour signals

`behavior` defaults to `process` only. Additional opt-in categories include JVM diagnostics, UI watches, file/reflection/bytecode/thread/native observations and more. Some rely on JFR and carry cost or may lose late records. See `Policy.java` and `Behavior.java` for the accepted names and implementation limits.

## Companion modules

The observer and host are extensible through trusted Java service providers:

- **JVM Events** (`zombie-jvm-events`) is a host-side `HostBlock` that streams selected JFR diagnostics.
- **Memory Watch** (`zombie-memory-watch`) is both a runtime Block and an observer-side `ObserverBlock` that samples fields and, with instrumentation, reports completed writes.
- **Async Trace** (`zombie-async-trace`) contributes ordered task boundaries through JFR so async work can be attributed to the submission that caused it.

Companion directories are listed in `observerBlocks`, for example:

```json
{
  "behavior": ["process", "jvm", "async"],
  "observerBlocks": ["blocks/jvm-events", "blocks/memory-watch"]
}
```

Each listed directory must contain `block.jar`. Observer Blocks cannot make the host succeed; a failing companion is contained and reported.

## Limits

BigBrother reports observations, not omniscience. Process polling can miss very short-lived children. Console attribution uses loader frames and thread identity and may remain unknown on async paths. JFR is sampled and can deliver late or lose events. Instrumentation watches cover supported direct stores, not every possible write. Async Trace covers supported executor signatures and may alter Runnable identity. Hashed or discarded payloads cannot be reconstructed from that session.

## Privacy

Logs are local by default. They can contain sensitive console text, paths, identifiers and target state. Review any session before sharing it. The optional `tools/submission` helper sends a reviewed file only when an operator runs it explicitly with a destination and credential; it is never started by Zombie itself. Never commit logs, trust state, delivery credentials or other local runtime files to this repository.
