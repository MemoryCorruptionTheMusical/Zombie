# Zombie

**Black Magic for Black Boxes**

Somewhere in a Java application is a boolean that was absolutely, positively, unequivocally `false` when you went to lunch.

It's `true` now.

Zombie lets you load the application, inspect live objects, call its methods from JavaScript and instrument the code that changed your boolean. With the right Block installed, you can watch the field and catch the bastard in the act.

We call the target application the **corpse**. It will be running for most of this procedure.

> Zombie loads Java. Blocks teach Zombie what it means.

## Before you raise the dead

**Assume Zombie has already been compromised.** The corpse, your scripts and every Block you approve share a JVM. Separate classloaders keep instances organized. They offer approximately the same protection as drawing a chalk circle around your laptop.

Use a disposable environment for unfamiliar code. Keep credentials and personal files out of it. Even reading a static field can run a class initializer.

If you just want something dead to look alive on a shelf, the ancient art of taxidermy has a considerably smaller attack surface.

## Your first resurrection

Bring **JDK 21 or newer**, **PowerShell 7** and a Java application you own or have permission to analyze. Core ships with its dependencies. You'll have to supply your own corpse.

From the repository root, with `JAVA_HOME` pointing at your JDK, run

```powershell
pwsh ./build.ps1
./dist/Zombie/Zombie.cmd
```

You can also pass `-JavaHome "C:\Program Files\Java\jdk-21"` to the build script. To launch without the Windows wrapper, run `java -jar core.jar` from `dist/Zombie/`.

> **Rebuilding deletes and recreates both `build/` and `dist/`.** Copy the staged `dist/Zombie/` folder somewhere permanent before adding Blocks, scripts, logs or anything else you'd like to see again.

1. Choose a target JAR or class directory on the splash screen.
2. Pet Lucky, the ASCII cat, to continue. Yes, this is a launch instruction.
3. Review any Blocks Zombie asks you to approve.
4. Open the script editor in the workbench.

## Ask the JVM a question

This runs in the workbench with Core alone. It looks up a Java class through the active instance, calls a static method to get a live object, then calls a method on that object.

```javascript
clear();

var Runtime = clazz("java.lang.Runtime");
var runtime = call(Runtime, "getRuntime");
print("Available processors: " + call(runtime, "availableProcessors"));
```

To inspect your own code, try `print(methods(clazz("example.MyClass")));` with the fully qualified name of a class in your application.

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

`ScriptRunner` runs one cooperative script at a time per workbench. A stop request has to wait for any blocking call into target code to return.

## How much will the JVM tolerate?

Each named instance gets its own target classloader, runtime state, console and Blocks. You can run two copies of the same application side by side and find out whether the bug follows the instance. Anything they share through the host JVM can still ruin the experiment.

Core can attach a Java agent to its own JVM, transform classes as they load and retransform already loaded classes where the JVM permits it. You may see a dynamic agent warning. The JDK has some opinions about what we're doing. Occasionally it has veto power.

The **Debugger**, **Inspector**, **Memory Watch** and **Async Trace** are separate Blocks. This repository contains Core and the BigBrother submission helper. See [Architecture](docs/ARCHITECTURE.md) for the moving parts.

## Blocks

A well-written Block gives the impression that the application shipped with a plugin engine. The original developer may be just as surprised as you are.

| Kind | What it adds |
| --- | --- |
| **Lazarus** | Stable names for classes, fields and methods, with mappings for each target. |
| **Tombstone** | Java code for adapters, instrumentation, script APIs and workbench controls. |
| **Grave** | Extensions that run before the target is raised and can extend Zombie itself. |

Place each Block in its own directory beside the others under `blocks/`, for example `blocks/inspector/block.json`. Zombie checks the immediate subdirectories and records approved fingerprints in `block-trust.json`. Changed Blocks require fresh approval.

If attachment fails, Core rolls back staged exports and UI contributions. It cannot unexecute arbitrary Java. We checked.

## BigBrother is watching

An independent observer JVM records sessions locally by default. You get a readable timeline for finding out what happened and detailed JSONL for proving to someone else that it happened.

Logs can include console output, paths, class names and field values. **Check your `delivery.json` before handling sensitive data.** A personal tester configuration with `autoUpload: true` sends completed sessions in the background. Shared configurations and manual submissions require approval. Keep personal delivery files private.

See [BigBrother](docs/BIGBROTHER.md) and [log submission](docs/SUBMISSION.md). Build with `-SkipSubmission` to omit the submission helper.

<details>
<summary>Launch profiles, donor JDKs and arguments</summary>

Some targets need a different JVM configuration from the host. Zombie looks for `<target-name>.launch.json` beside the target JAR. A profile can request a restart with a different Java runtime and staged module patches from a donor JDK. Runtime paths stay outside the profile. The launcher exposes Auto, None and Browse options. On Java 26, Auto recognizes a specific Alora client revision by SHA-256 and offers the Applet patch from a donor JDK 21. You can select the same profile manually from launch-profiles/ for other compatible Alora revisions.

Click **Args...** on the splash screen to add, edit, remove or reorder arguments. Auto saves beside the target JAR, Browse edits the selected profile, and None offers to enable Auto on save. The dialog shows the destination before saving. Each row is a literal argument. Removing all rows saves an empty array. Arguments are stored in plain text.

For `example.jar`, save this as `example.launch.json` to pass arguments to the target’s `main(String[] args)`.

```json
{
  "args": ["--world", "My Test World", "--debug"]
}
```

Each string is one argument, including spaces or an empty string. You can also add `args` alongside `java` and `modulePatches`. An args-only profile uses the current JVM on a normal startup. Launch and +Instance reuse the arguments selected at startup. Reopen Zombie to pick up edits. Choosing None or omitting `args` passes an empty array. These are application arguments, not JVM flags.

</details>

<details>
<summary>Workbench settings and autorun</summary>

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

</details>

## License

[The MIT License II: Dark Enough to Blind](LICENSE). We made a sequel. Anish Kapoor should read the whole thing.

Bundled dependencies retain their own licenses. See [third-party notices](THIRD-PARTY-NOTICES.md).
