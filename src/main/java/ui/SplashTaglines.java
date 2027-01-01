package ui;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

public class SplashTaglines {

    public List<String> taglines = List.of(
        "Raise the Dead. Read the Heap.",
        "Your JAR Has Secrets. We Have Reflection.",
        "Java Was a Mistake. Let's Inspect It.",
        "Reflection, Resurrection, Poor Decisions.",
        "It Worked on My ClassLoader.",
        "Because private is more of a suggestion.",
        "setAccessible(true) and Other Acts of Necromancy.",
        "Black-Box Java, Meet Black Magic.",
        "Static Analysis Is for Things That Sit Still.",
        "Violating encapsulation...",
        "Asking private fields nicely...",
        "Turning setAccessible(true) into a design philosophy...",
        "Consulting the forbidden Javadocs...",
        "Performing necromancy on bytecode...",
        "Please ignore the screaming from the JVM...",
        "Your obfuscator did its best.",
        "If you wish to make an apple pie from scratch, you must first reflect the universe.",
        "This probably seemed private when they compiled it.",
        "Undefined behavior is still behavior.",
        "Applying industry-standard bytecode necromancy...",
        "The JVM has declined to comment.",
        "Have you tried reflecting harder?"
    );

    public String random() {
        return taglines.get(
            ThreadLocalRandom.current().nextInt(taglines.size())
        );
    }
}
