package ict.minesunshineone.grilling.fluid.compat;

import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.asm.AsmVisitorWrapper;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.ClassReader;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.ClassWriter;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.MethodVisitor;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.Opcodes;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** MC 26.3+ ASM visitors for Entity swimming/crawling and LivingEntity travel/jump/FloatGoal. */
final class NativeOilMotionHook26_3 {
    private static final String ENTITY = NativeOilEntityPhysics26_3.ENTITY.replace('.', '/');
    private static final String LIVING = NativeOilEntityPhysics26_3.LIVING.replace('.', '/');
    private static final String BRIDGE = NativeOilEntityPhysics26_3.MOTION_BRIDGE.replace('.', '/');

    private NativeOilMotionHook26_3() { }

    private static void wrap(MethodVisitor visitor, String method, String input, String result) {
        visitor.visitVarInsn(Opcodes.ALOAD, 0);
        visitor.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, method, "(" + input + "Ljava/lang/Object;)" + result, false);
    }

    static DynamicType.Builder<?> entityVisitor(DynamicType.Builder<?> builder) {
        return builder.visit(new AsmVisitorWrapper.ForDeclaredMethods()
                .method(named("updateSwimming").and(takesArguments(0)), (type, method, visitor, context, pool, writer, reader) ->
                        new MethodVisitor(Opcodes.ASM9, visitor) {
                            private int contact;
                            private int eye;
                            private int foot;

                            @Override
                            public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
                                if (opcode == Opcodes.INVOKEVIRTUAL && "net/minecraft/world/level/material/FluidState".equals(owner)
                                        && "is".equals(name) && "(Lnet/minecraft/tags/TagKey;)Z".equals(desc)) {
                                    this.foot++;
                                    super.visitInsn(Opcodes.SWAP);
                                    super.visitInsn(Opcodes.DUP_X1);
                                    super.visitInsn(Opcodes.SWAP);
                                    super.visitMethodInsn(opcode, owner, name, desc, itf);
                                    super.visitInsn(Opcodes.SWAP);
                                    wrap(this.mv, "swimFoot", "ZLjava/lang/Object;", "Z");
                                    return;
                                }
                                super.visitMethodInsn(opcode, owner, name, desc, itf);
                                if (opcode == Opcodes.INVOKEVIRTUAL && ENTITY.equals(owner) && "()Z".equals(desc)) {
                                    if ("isInWater".equals(name)) {
                                        this.contact++;
                                        wrap(this.mv, "jumpWater", "Z", "Z");
                                    }
                                    if ("isUnderWater".equals(name)) {
                                        this.eye++;
                                        wrap(this.mv, "swimEye", "Z", "Z");
                                    }
                                }
                            }

                            @Override
                            public void visitEnd() {
                                if (this.contact != 1 || this.eye != 1 || this.foot != 1) {
                                    throw new IllegalStateException("Native swimming layout changed: " + this.contact + "/" + this.eye + "/" + this.foot);
                                }
                                super.visitEnd();
                            }
                        })
                .method(named("isVisuallyCrawling").and(takesArguments(0)), (type, method, visitor, context, pool, writer, reader) ->
                        new MethodVisitor(Opcodes.ASM9, visitor) {
                            private int contact;

                            @Override
                            public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
                                super.visitMethodInsn(opcode, owner, name, desc, itf);
                                if (opcode == Opcodes.INVOKEVIRTUAL && ENTITY.equals(owner)
                                        && "isInWater".equals(name) && "()Z".equals(desc)) {
                                    this.contact++;
                                    wrap(this.mv, "jumpWater", "Z", "Z");
                                }
                            }

                            @Override
                            public void visitEnd() {
                                if (this.contact != 1) {
                                    throw new IllegalStateException("Native crawling layout changed: " + this.contact);
                                }
                                super.visitEnd();
                            }
                        })
                .writerFlags(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS)
                .readerFlags(ClassReader.EXPAND_FRAMES));
    }

    static DynamicType.Builder<?> visitor(DynamicType.Builder<?> builder) {
        return builder.visit(Advice.to(TravelCondition.class).on(named("shouldTravelInFluid").and(takesArguments(1))))
                .visit(new AsmVisitorWrapper.ForDeclaredMethods()
                        .method(named("travelInFluid").and(takesArguments(1)), (type, method, visitor, context, pool, writer, reader) ->
                                new MethodVisitor(Opcodes.ASM9, visitor) {
                                    private int calls;

                                    @Override
                                    public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
                                        super.visitMethodInsn(opcode, owner, name, desc, itf);
                                        if (opcode == Opcodes.INVOKEVIRTUAL && LIVING.equals(owner)
                                                && "isInWater".equals(name) && "()Z".equals(desc)) {
                                            this.calls++;
                                            wrap(this.mv, "water", "Z", "Z");
                                        }
                                    }

                                    @Override
                                    public void visitEnd() {
                                        if (this.calls != 1) {
                                            throw new IllegalStateException("Native fluid travel choice changed: " + this.calls);
                                        }
                                        super.visitEnd();
                                    }
                                })
                        .method(named("aiStep").and(takesArguments(0)), (type, method, visitor, context, pool, writer, reader) ->
                                new MethodVisitor(Opcodes.ASM9, visitor) {
                                    private boolean jumping;
                                    private int starts;
                                    private int heights;
                                    private int water;
                                    private int shallow;
                                    private int jumps;

                                    @Override
                                    public void visitLdcInsn(Object value) {
                                        if ("jump".equals(value)) {
                                            this.jumping = true;
                                            this.starts++;
                                        }
                                        super.visitLdcInsn(value);
                                    }

                                    @Override
                                    public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
                                        if (this.jumping && opcode == Opcodes.INVOKEVIRTUAL && LIVING.equals(owner)
                                                && "jumpInLiquid".equals(name) && "(Lnet/minecraft/tags/TagKey;)V".equals(desc)) {
                                            this.jumps++;
                                            super.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "jump", "(Ljava/lang/Object;Ljava/lang/Object;)V", false);
                                            return;
                                        }
                                        super.visitMethodInsn(opcode, owner, name, desc, itf);
                                        if (this.jumping && opcode == Opcodes.INVOKEVIRTUAL && LIVING.equals(owner)) {
                                            if ("getFluidHeight".equals(name) && "(Lnet/minecraft/tags/TagKey;)D".equals(desc)) {
                                                this.heights++;
                                                wrap(this.mv, "jumpHeight", "D", "D");
                                            }
                                            if ("isInWater".equals(name) && "()Z".equals(desc)) {
                                                this.water++;
                                                wrap(this.mv, "jumpWater", "Z", "Z");
                                            }
                                            if ("isInShallowFluid".equals(name) && "(Lnet/minecraft/tags/TagKey;)Z".equals(desc)) {
                                                this.shallow++;
                                                wrap(this.mv, "shallow", "Z", "Z");
                                            }
                                        }
                                        if (this.jumping && "pop".equals(name) && "net/minecraft/util/profiling/ProfilerFiller".equals(owner)) {
                                            this.jumping = false;
                                        }
                                    }

                                    @Override
                                    public void visitEnd() {
                                        if (this.starts != 1 || this.heights != 2 || this.water != 1 || this.shallow != 1 || this.jumps != 2) {
                                            throw new IllegalStateException("Native fluid jump layout changed: "
                                                    + this.starts + "/" + this.heights + "/" + this.water + "/" + this.shallow + "/" + this.jumps);
                                        }
                                        super.visitEnd();
                                    }
                                })
                        .writerFlags(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS)
                        .readerFlags(ClassReader.EXPAND_FRAMES));
    }

    public static final class TravelCondition {
        @Advice.OnMethodExit
        public static void exit(
                @Advice.This Object actor,
                @Advice.Argument(0) Object state,
                @Advice.Return(readOnly = false) boolean result
        ) {
            result = NativeOilMotionBridge26_3.should(result, actor, state);
        }
    }

    public static final class FloatGoalAdvice {
        @Advice.OnMethodExit
        public static void exit(
                @Advice.FieldValue("mob") Object actor,
                @Advice.FieldValue("fluid") Object tag,
                @Advice.Return(readOnly = false) boolean result
        ) {
            result = NativeOilMotionBridge26_3.goal(result, actor, tag);
        }
    }
}
