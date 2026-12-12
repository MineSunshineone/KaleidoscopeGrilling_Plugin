package ict.minesunshineone.grilling.fluid.compat;

import net.momirealms.craftengine.libraries.bytebuddy.asm.AsmVisitorWrapper;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.ClassReader;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.ClassWriter;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.Label;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.MethodVisitor;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.Opcodes;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** MC 1.21.1-26.2 ItemEntity.tick() fluid-movement hook. */
final class NativeOilItemHookLegacy {
    private static final String ITEM = NativeOilEntityPhysicsLegacy.ITEM.replace('.', '/');
    private static final String BRIDGE = NativeOilEntityPhysicsLegacy.ITEM_BRIDGE.replace('.', '/');

    private NativeOilItemHookLegacy() { }

    static DynamicType.Builder<?> visitor(DynamicType.Builder<?> builder) {
        return visitor(builder, BRIDGE);
    }

    static DynamicType.Builder<?> visitor(DynamicType.Builder<?> builder, String bridgeClass) {
        String bridgeInternal = bridgeClass.replace('.', '/');
        return builder.visit(new AsmVisitorWrapper.ForDeclaredMethods()
                .method(named("tick").and(takesArguments(0)), (type, method, visitor, context, pool, writer, reader) ->
                        new MethodVisitor(Opcodes.ASM9, visitor) {
                            private final Label nativeChoice = new Label();
                            private final Label afterChoice = new Label();
                            private int water;
                            private int gravity;

                            @Override
                            public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean itf) {
                                if (opcode == Opcodes.INVOKEVIRTUAL && owner.equals(ITEM)
                                        && "isInWater".equals(name) && "()Z".equals(descriptor)) {
                                    this.water++;
                                    super.visitInsn(Opcodes.DUP);
                                    super.visitMethodInsn(Opcodes.INVOKESTATIC, bridgeInternal, "move", "(Ljava/lang/Object;)Z", false);
                                    super.visitJumpInsn(Opcodes.IFEQ, this.nativeChoice);
                                    super.visitInsn(Opcodes.POP);
                                    super.visitJumpInsn(Opcodes.GOTO, this.afterChoice);
                                    super.visitLabel(this.nativeChoice);
                                }
                                super.visitMethodInsn(opcode, owner, name, descriptor, itf);
                                if (opcode == Opcodes.INVOKEVIRTUAL && owner.equals(ITEM)
                                        && "applyGravity".equals(name) && "()V".equals(descriptor)) {
                                    this.gravity++;
                                    super.visitLabel(this.afterChoice);
                                }
                            }

                            @Override
                            public void visitEnd() {
                                if (this.water != 1 || this.gravity != 1) {
                                    throw new IllegalStateException("Native item fluid choice changed: water=" + this.water + ", gravity=" + this.gravity);
                                }
                                super.visitEnd();
                            }
                        })
                .writerFlags(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS)
                .readerFlags(ClassReader.EXPAND_FRAMES));
    }
}
