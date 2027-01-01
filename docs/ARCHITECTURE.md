# Architecture

Zombie is built around one boundary: **Core provides mechanisms; Blocks provide meaning.**

Core knows how to load Java, inspect and invoke members, transform classes, run scripts and host isolated application instances. It does not know what any particular class or method means to its application. That knowledge lives in Blocks and their declarative definitions.

## Runtime composition

At startup Zombie:

1. Enables BigBrother if configured and loads `zombie.properties`.
2. Shows the Lucky launcher and reads the selected target JAR or class directory.
3. Attempts to attach the in-process Java instrumentation agent.
4. Discovers installed Blocks, checks their fingerprints against the local trust store, and obtains operator approval for new or changed code.
5. Lets Grave Blocks run before the target is raised.
6. Creates the default `AppInstance`, attaches runtime Blocks and publishes the scripting API.
7. Opens the Swing workbench.

Failure is contained at the Block boundary. An addon that fails to attach contributes neither exports nor UI, while Core and healthy Blocks continue.

## Source map

| Package | Responsibility |
| --- | --- |
| `zombie` | Application entry point and startup lifecycle |
| `ui` | Swing workbench, launcher, consoles and settings |
| `config` | `zombie.properties` and per-target launch profiles |
| `console` | Typed console messages and `ConsoleBus` |
| `reflection` | Member lookup, conversion, invocation and accessibility helpers |
| `script` | Rhino integration, script runner, scripting API and small GUI helpers |
| `client` | Target loading, corpse classloader, per-instance system/Swing isolation |
| `core.instrumentation` | Agent attachment, class mutation, retransformation and hook dispatch |
| `block.block` | Block manifests, discovery, admission, trust, lifecycle and context |
| `block.resolver` | Definitions, validators, reflection targets and obfuscation maps |
| `block.proteus` | Declarative Block runtime (public addon name: Lazarus) |
| `block.nirvana` | Compatibility mapping for older Block shapes |
| `block.ui` | UI contributions made by Blocks |
| `bigbrother` | Independent session observation and optional log submission support |

## AppInstance

An `AppInstance` is one raised target environment. It owns:

- a `CorpseClassLoader` that defines the target's classes;
- per-instance target system state, console streams and, where available, Swing context;
- attached Blocks and their private contexts;
- public script exports and Block UI contributions;
- the active script console and reflection API state.

Multiple instances can load the same target bytes without sharing application static state. JVM-global facilities still exist; isolation is loader-scoped and this is not a security sandbox.

## Blocks and granular names

**Block** is the umbrella term for externally loaded addons. When precision matters:

- **Lazarus** Blocks are declarative. A definition describes canonical classes, fields, methods and their types. A named obfuscation map translates those identities to the physical names of a particular target build. The runtime resolves typed reflection targets and exposes shorthand to scripts without adding behaviour. Legacy `"type":"proteus"` manifests and `Proteus*` class names are compatibility spellings.
- **Tombstone** Blocks are Java-backed addons. They implement `ApiBlock.attach`, may stage exports and UI, and can use any JVM or Core facility. Legacy `"type":"java"` is the compatibility spelling and is still the default when type is omitted.
- **Grave** Blocks run before the target is raised and may modify Zombie's own runtime. A manifest uses the Grave type and entry point.

Nirvana translates older internal names used by Blocks across runtime API changes so that already-built addons keep working.

### Manifest

`block.json` names the Block, its type/entry point, JAR file, optional definition, dependencies and named target maps. Target map keys are arbitrary identifiers local to that Block.

### Admission and trust

The trust store records a SHA-512 directory fingerprint per Block name. The fingerprint detects change; it is not a signature and says nothing about whether code is safe. First use and changed fingerprints require operator approval. Alternatively, a pre-populated local trust file may be supplied for automated lab environments.

### Transactional attachment

`BlockContext` stages target maps, exports and UI registrations. `AppInstance` commits them only after `attach` completes and naming conflicts pass validation. Removal unregisters contributions and releases Block-owned resources where the Block supports it.

## Definitions and resolution

A definition declares classes, fields and methods with expected names, types, staticness, returns and parameter lists. A validator checks those claims against the live target loader. Obfuscation maps separate stable semantic keys from physical identifiers; method keys include full parameter signatures.

Resolution is intentionally capable of failing loudly on stale claims. Blocks decide how eagerly to resolve: a Block may validate only what it needs now and resolve optional APIs on first use. Reflection helpers remain available to scripts regardless of whether a Block publishes a semantic wrapper.

The raw reflection escape hatch is part of the design. A Block is convenience and reusable knowledge, not a cage.

## Bytecode instrumentation

`AgentInstaller` builds a small agent JAR at runtime and attaches it to Zombie's own JVM, preferring a helper process when self-attach needs it. `CorpseMutation` owns transformation and retransformation; `CorpseTransformers` is the loader-aware chain used both by the agent path and by the no-agent loader fallback.

`CorpseHooks` dispatches structured method-entry payloads by owning loader. `Instructions` provides ASM-based instruction queries and rewriting used by higher-level features.

Instrumentation is capability-dependent:

- pre-load transformation works through the loader even when the agent is unavailable;
- live retransformation requires a capable JVM and agent;
- some loaded classes are not modifiable;
- failures must not be mistaken for successful mutation.

The bundled Debugger and Memory Watch repositories consume these mechanisms. They are not privileged Core features.

## Scripting runtime

Rhino evaluates scripts on a dedicated worker thread. `ScriptRunner` installs `sleep`, `running` and `gui`, routes `print` to the instance console and records outcomes for BigBrother. Stopping is cooperative; a script waiting inside target code cannot be forcibly unwound safely. A runner accepts one script at a time.

Java Blocks publish richer objects through exports. Lazarus publishes declarative member handles. Raw reflection remains the fallback while exploring an unknown target.

## Observability boundary

BigBrother is deliberately an independent process so that a host failure does not erase its own evidence. Core reports runtime and Block lifecycle through `ExitTrace`; console traffic travels through `ConsoleBus`. See [BIGBROTHER.md](BIGBROTHER.md).
