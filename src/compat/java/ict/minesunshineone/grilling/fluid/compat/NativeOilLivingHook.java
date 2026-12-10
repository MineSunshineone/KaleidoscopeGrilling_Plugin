package ict.minesunshineone.grilling.fluid.compat;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.libraries.bytebuddy.asm.AsmVisitorWrapper;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.ClassReader;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.ClassWriter;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.MethodVisitor;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.Opcodes;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Multi-version (1.21.1-26.3) breathing predicate hook (selects shouldEffectsRefillAirsupply on >=26.3, else hasWaterBreathing). */
final class NativeOilLivingHook {
    private static final String ENTITY = Entity.class.getName().replace('.', '/');
    private static final String LIVING = LivingEntity.class.getName().replace('.', '/');
    private static final String BRIDGE = NativeOilLivingBridge.class.getName().replace('.', '/');
    private static final String REFILL_METHOD = resolveRefillMethod();

    private NativeOilLivingHook() { }

    private static String resolveRefillMethod() {
        try {
            net.minecraft.world.effect.MobEffectUtil.class.getDeclaredMethod("shouldEffectsRefillAirsupply", LivingEntity.class);
            return "shouldEffectsRefillAirsupply";
        } catch (NoSuchMethodException legacy) {
            return "hasWaterBreathing";
        }
    }

    static DynamicType.Builder<?> visitor(DynamicType.Builder<?> builder) {
        return builder.visit(Advice.to(Scope.class).on(named("baseTick").and(takesArguments(0))))
                .visit(new AsmVisitorWrapper.ForDeclaredMethods()
                        .method(named("baseTick").and(takesArguments(0)), (type, method, visitor, context, pool, writer, reader) ->
                                new MethodVisitor(Opcodes.ASM9, visitor) {
                                    private int sample;
                                    private int eye;
                                    private int breather;
                                    private int refill;
                                    private int dismount;

                                    @Override
                                    public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean itf) {
                                        super.visitMethodInsn(opcode, owner, name, descriptor, itf);
                                        String hook = null;
                                        if (opcode == Opcodes.INVOKESPECIAL && ENTITY.equals(owner)
                                                && "baseTick".equals(name) && "()V".equals(descriptor)) {
                                            this.sample++;
                                            super.visitVarInsn(Opcodes.ALOAD, 0);
                                            super.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "sample", "(Ljava/lang/Object;)V", false);
                                        }
                                        if (opcode == Opcodes.INVOKEVIRTUAL && LIVING.equals(owner)
                                                && "isEyeInFluid".equals(name) && "(Lnet/minecraft/tags/TagKey;)Z".equals(descriptor)) {
                                            this.eye++;
                                            hook = "eye";
                                        }
                                        if (opcode == Opcodes.INVOKEVIRTUAL && LIVING.equals(owner)
                                                && "canBreatheUnderwater".equals(name) && "()Z".equals(descriptor)) {
                                            this.breather++;
                                            hook = "waterBreather";
                                        }
                                        if (opcode == Opcodes.INVOKESTATIC && "net/minecraft/world/effect/MobEffectUtil".equals(owner)
                                                && REFILL_METHOD.equals(name)) {
                                            this.refill++;
                                            hook = "refill";
                                        }
                                        if (opcode == Opcodes.INVOKEVIRTUAL && (ENTITY.equals(owner) || LIVING.equals(owner))
                                                && "dismountsUnderwater".equals(name) && "()Z".equals(descriptor)) {
                                            this.dismount++;
                                            hook = "dismount";
                                        }
                                        if (hook != null) {
                                            super.visitVarInsn(Opcodes.ALOAD, 0);
                                            super.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, hook, "(ZLjava/lang/Object;)Z", false);
                                        }
                                    }

                                    @Override
                                    public void visitEnd() {
                                        if (this.sample != 1 || this.eye != 1 || this.breather != 1 || this.refill != 1 || this.dismount != 1) {
                                            throw new IllegalStateException("Native living breath layout changed: "
                                                    + this.sample + "/" + this.eye + "/" + this.breather + "/" + this.refill + "/" + this.dismount);
                                        }
                                        super.visitEnd();
                                    }
                                })
                        .writerFlags(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS)
                        .readerFlags(ClassReader.EXPAND_FRAMES));
    }

    public static final class Scope {
        @Advice.OnMethodEnter
        public static boolean enter(@Advice.This Object actor) {
            return NativeOilLivingBridge.begin(actor);
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class)
        public static void exit(@Advice.This Object actor, @Advice.Enter boolean entered) {
            if (entered) {
                NativeOilLivingBridge.end(actor);
            }
        }
    }
}
