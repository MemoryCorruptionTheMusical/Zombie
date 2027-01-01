# Zombie

**Black Magic for Black Boxes**

Zombie is a general-purpose Java dynamic analysis, reverse-engineering, instrumentation, and scripting platform.

Point it at a JAR or class directory. Zombie loads the application into its own classloader, exposes the running JVM to Rhino JavaScript and Java extensions, and gives you the machinery to inspect or change that application while it runs. Neither Zombie nor its Core contains knowledge of any particular target.

> Zombie loads Java. Blocks teach Zombie what it means.

## What it does

- **Loads arbitrary Java targets.** JAR files and class directories are supported. Multiple named `AppInstance`s can live in one host, each with its own classloader, target runtime state, Blocks and consoles.
- **Exposes live objects to scripts.** Rhino runs with reflection primitives such as `clazz`, `get`, `set`, `call`, `callAs`, `fields` and `methods`, alongside Block-provided APIs.
- **Instruments running bytecode.** Core can attach a Java agent to its own JVM, transform classes before definition, retransform loaded classes where the JVM permits it, and register loader-scoped hooks. The optional Debugger and Memory Watch Blocks build on these mechanisms.
- **Extends through Blocks.** A Block is an externally loaded addon. The public vocabulary distinguishes:
  - **Lazarus** — declarative definitions and obfuscation maps that give target members stable names.
  - **Tombstone** — Java-backed Blocks that add behaviour, adapters, instrumentation or UI.
  - **Grave** — addons that run before the target is raised and may extend Zombie itself.
- **Watches itself with BigBrother.** An independent observer JVM records session evidence, process activity, console output and script outcomes in structured JSONL plus a human-readable timeline.
- **Stays out of your way.** The built-in Swing workbench provides a script editor, syntax highlighting, per-instance consoles and Block-provided controls. It is an operator console, not an IDE.

## Repository layout

```text
zombie-core/
├─ src/main/java/          Core runtime, UI, scripting, Block system, BigBrother
├─ lib/                    Vendored runtime dependencies and attribution
├─ tools/submission/       Optional BigBrother log-submission helper
├─ packaging/              Windows launchers copied into the staged distribution
├─ build.ps1               Builds Core and stages a runnable distribution
├─ LICENSE                 Zombie MIT License
└─ THIRD-PARTY-NOTICES.md  Dependency attribution
```

Companion repositories are maintained separately: `zombie-debugger`, `zombie-inspector`, `zombie-memory-watch`, `zombie-async-trace` and `zombie-jvm-events`.

## Requirements

- **JDK 21 or newer** to build and run. The build targets `--release 21`.
- **PowerShell 7** (`pwsh`) for the provided build script. The runtime itself is ordinary Java and the staged JAR can be launched directly.

No target application is bundled. Bring an application you own or are authorized to analyze.

## Build

Set `JAVA_HOME` to a JDK, or pass its location explicitly:

```powershell
pwsh ./build.ps1 -JavaHome "C:\Program Files\Java\jdk-21"
```

The script compiles Core and the optional submission helper, then stages a runnable folder:

```text
dist/Zombie/
├─ core.jar
├─ submit.jar              (unless -SkipSubmission is used)
├─ lib/
├─ licenses/
├─ Zombie.cmd
└─ Submit Logs.cmd
```

Generated `build/` and `dist/` folders are ignored by Git.

See [docs/SUBMISSION.md](docs/SUBMISSION.md) for automatic background upload with a personal console-issued tester configuration, shared release settings and manual submission.

## Run

```powershell
./dist/Zombie/Zombie.cmd
```

or, from the staged folder:

```powershell
java -jar core.jar
```

On the splash screen, choose a target JAR, then pet Lucky to continue. Zombie creates the default instance, discovers installed Blocks under `./blocks`, asks for approval of any untrusted or changed Block, and opens the workbench.

The first-run default target is `./target.jar`. Settings are stored in `zombie.properties` in the working directory:

```properties
client.jar=./target.jar
instance.defaultName=Main
script.autorun=./scripts/autorun.js
script.loadAutorun=true
editor.font=Monospaced
editor.fontSize=14
editor.syntaxHighlighting=true
console.timestamps=true
console.autoScroll=true
ui.theme=dark
```

## Scripting

Every script starts with `clear();` by convention. The reflection helpers work against the active instance; Block exports appear through `api.export(name)`.

```javascript
clear();

var Runtime = clazz("java.lang.Runtime");
var runtime = call(Runtime, "getRuntime");
print("Available processors: " + call(runtime, "availableProcessors"));
```

Useful entry points:

| API | Purpose |
| --- | --- |
| `clazz(name)` | Resolve a class through the active target loader |
| `get(target, name)` / `set(target, name, value)` | Read or write fields |
| `call(target, name, ...args)` | Invoke methods with automatic overload matching |
| `callAs(target, name, parameterTypes, ...args)` | Invoke an overload explicitly |
| `fields(x)` / `methods(x)` | Inspect the target's members |
| `instance(name)` / `api.instances` | Work with named instances |
| `api.export(name)` | Access an API published by an attached Block |
| `sleep(ms)` / `running()` | Cooperative pacing and stop checks |

`ScriptRunner` runs one cooperative script at a time per workbench. Stopping is cooperative: a script blocked inside target code returns when that call returns.

## Launch profiles

Some targets need a different JVM configuration from the host. Zombie looks for `<target-name>.launch.json` beside the target JAR. A profile can request a restart with a different Java runtime and staged module patches from a donor JDK. Runtime paths stay outside the profile. The launcher exposes Auto, None and Browse options. On Java 26, Auto recognizes the bundled Alora reference revision by SHA-256 and offers the Applet patch from a donor JDK 21. You can select the same profile manually from launch-profiles/ for other compatible Alora revisions.

Click **Args...** on the splash screen to add, edit, remove or reorder arguments. Auto saves beside the target JAR, Browse edits the selected profile, and None offers to enable Auto on save. The dialog shows the destination before saving. Each row is a literal argument. Removing all rows saves an empty array. Arguments are stored in plain text.

For `example.jar`, save this as `example.launch.json` to pass arguments to the target’s `main(String[] args)`.

```json
{
  "args": ["--world", "My Test World", "--debug"]
}
```

Each string is one argument, including spaces or an empty string. You can also add `args` alongside `java` and `modulePatches`. An args-only profile uses the current JVM on a normal startup. Launch and +Instance reuse the arguments selected at startup. Reopen Zombie to pick up edits. Choosing None or omitting `args` passes an empty array. These are application arguments, not JVM flags.

## Blocks

Blocks are trusted executable code, not a plugin sandbox. They run with the same permissions as Zombie. Discovery scans immediate children of `./blocks`; a Block is a directory with a `block.json`.

To install a companion Block, build its repository and copy the produced folder under `dist/Zombie/blocks/`. Approved Blocks are fingerprinted in `block-trust.json`; a changed Block requires fresh approval.

Block attachment is transactional. If a Block fails to attach, its staged exports and UI contributions are rolled back while Core and unrelated Blocks remain usable.

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the component overview and [docs/BIGBROTHER.md](docs/BIGBROTHER.md) for the observation system.

## Trust model and privacy

- **Targets are not sandboxed from each other or from the host.** Isolation is loader-scoped and improves per-instance behaviour, but this is a shared-JVM analysis tool. Use disposable environments for untrusted targets.
- **Blocks are code.** Only load Blocks you have reviewed and trust.
- **Reading can execute target code.** Loading a class or reading a static field may run initializers. The Inspector and scripts deliberately allow this; understand the target before inspecting it.
- **The agent is deliberately attached to the host JVM.** Dynamic agent loading may print warnings from the JDK. Some targets or JVMs may prohibit particular reflective or retransformation operations.
- **BigBrother is enabled by default and records locally.** Logs can contain console text, paths, class names, field values and other sensitive material. They are not uploaded automatically. Review them before sharing.

The workbench is an Alpha-stage research tool. Capabilities described here are bounded by the JVM's own rules and by what the target permits.

## Licence

Zombie is released under the custom MIT-style **Zombie MIT License**. See [LICENSE](LICENSE). The bundled dependencies remain under their own licences; see [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).
