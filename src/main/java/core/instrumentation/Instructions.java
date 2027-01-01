package core.instrumentation;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import org.objectweb.asm.*;

/**
 * Instruction sites use JVM internal names and descriptors. Offsets refer to the
 * input of this pass. Discovery does not load or initialize referenced classes.
 */
public final class Instructions {
    private Instructions() {}

    public record Site(String caller, String method, String methodDescriptor, int offset, int line,
                       int opcode, String owner, String name, String descriptor, Object operand) {
        public boolean readsField() { return opcode == Opcodes.GETFIELD || opcode == Opcodes.GETSTATIC; }
        public boolean writesField() { return opcode == Opcodes.PUTFIELD || opcode == Opcodes.PUTSTATIC; }
        public boolean invokes() { return opcode >= Opcodes.INVOKEVIRTUAL && opcode <= Opcodes.INVOKEDYNAMIC; }
    }

    @FunctionalInterface
    public interface Edit {
        /** Emit to out. Call original.run() at the desired position, or omit it to replace. */
        void emit(Site site, MethodVisitor out, Runnable original);
    }

    public static List<Site> find(byte[] bytes, Predicate<Site> match) {
        var result = new ArrayList<Site>();
        var reader = new Reader(bytes);
        reader.accept(new Scan(reader, null, site -> {
            if (match.test(site)) result.add(site);
            return false;
        }, null), ClassReader.SKIP_FRAMES);
        return List.copyOf(result);
    }

    /**
     * Straight-line edits must preserve stack types and locals at existing frame
     * boundaries. Computes maxima, retains frames, and never resolves target types.
     * Returns the same array when no site matched.
     */
    public static byte[] rewrite(byte[] bytes, Predicate<Site> match, Edit edit) {
        var reader = new Reader(bytes);
        var writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        var scan = new Scan(reader, writer, match, edit);
        reader.accept(scan, 0);
        return scan.changed ? writer.toByteArray() : bytes;
    }

    private static final class Reader extends ClassReader {
        int offset;
        Reader(byte[] bytes) { super(bytes); }
        @Override protected void readBytecodeInstructionOffset(int offset) { this.offset = offset; }
    }

    private static final class Scan extends ClassVisitor {
        final String caller;
        final Reader reader;
        final Predicate<Site> match;
        final Edit edit;
        boolean changed;

        Scan(Reader reader, ClassWriter writer, Predicate<Site> match, Edit edit) {
            super(Opcodes.ASM9, writer);
            this.reader = reader;
            caller = reader.getClassName();
            this.match = match;
            this.edit = edit;
        }

        @Override public MethodVisitor visitMethod(int access, String method, String desc,
                                                   String signature, String[] exceptions) {
            var output = super.visitMethod(access, method, desc, signature, exceptions);
            return new MethodVisitor(Opcodes.ASM9, output) {
                int line = -1;

                @Override public void visitLineNumber(int number, Label start) {
                    line = number;
                    super.visitLineNumber(number, start);
                }

                void site(int opcode, String owner, String name, String descriptor, Object operand, Runnable original) {
                    var site = new Site(caller, method, desc, reader.offset, line,
                            opcode, owner, name, descriptor, operand);
                    if (match.test(site)) {
                        changed = true;
                        edit.emit(site, mv, original);
                    } else if (mv != null) {
                        original.run();
                    }
                }

                @Override public void visitInsn(int op) {
                    site(op, null, null, null, null,
                            () -> mv.visitInsn(op));
                }

                @Override public void visitIntInsn(int op, int value) {
                    site(op, null, null, null, value,
                            () -> mv.visitIntInsn(op, value));
                }

                @Override public void visitVarInsn(int op, int slot) {
                    site(op, null, null, null, slot,
                            () -> mv.visitVarInsn(op, slot));
                }

                @Override public void visitTypeInsn(int op, String type) {
                    site(op, type, null, null, null,
                            () -> mv.visitTypeInsn(op, type));
                }

                @Override public void visitFieldInsn(int op, String owner, String name, String descriptor) {
                    site(op, owner, name, descriptor, null,
                            () -> mv.visitFieldInsn(op, owner, name, descriptor));
                }

                @Override public void visitMethodInsn(int op, String owner, String name, String descriptor, boolean itf) {
                    site(op, owner, name, descriptor, itf,
                            () -> mv.visitMethodInsn(op, owner, name, descriptor, itf));
                }

                @Override public void visitInvokeDynamicInsn(String name, String descriptor, Handle bootstrap, Object... args) {
                    site(Opcodes.INVOKEDYNAMIC, null, name, descriptor, bootstrap,
                            () -> mv.visitInvokeDynamicInsn(name, descriptor, bootstrap, args));
                }

                @Override public void visitJumpInsn(int op, Label target) {
                    site(op, null, null, null, null,
                            () -> mv.visitJumpInsn(op, target));
                }

                @Override public void visitLdcInsn(Object value) {
                    site(Opcodes.LDC, null, null, null, value,
                            () -> mv.visitLdcInsn(value));
                }

                @Override public void visitIincInsn(int slot, int amount) {
                    site(Opcodes.IINC, null, null, null, slot,
                            () -> mv.visitIincInsn(slot, amount));
                }

                @Override public void visitTableSwitchInsn(int min, int max, Label fallback, Label... targets) {
                    site(Opcodes.TABLESWITCH, null, null, null, null,
                            () -> mv.visitTableSwitchInsn(min, max, fallback, targets));
                }

                @Override public void visitLookupSwitchInsn(Label fallback, int[] keys, Label[] targets) {
                    site(Opcodes.LOOKUPSWITCH, null, null, null, null,
                            () -> mv.visitLookupSwitchInsn(fallback, keys, targets));
                }

                @Override public void visitMultiANewArrayInsn(String descriptor, int dimensions) {
                    site(Opcodes.MULTIANEWARRAY, null, null, descriptor, dimensions,
                            () -> mv.visitMultiANewArrayInsn(descriptor, dimensions));
                }
            };
        }
    }
}
