package ict.minesunshineone.grilling.fluid.compat;

import net.momirealms.craftengine.libraries.bytebuddy.asm.AsmVisitorWrapper;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.ClassReader;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.ClassWriter;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.MethodVisitor;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.Opcodes;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Reuse the state already read by the core; no duplicate world query on the pathfinding hot path. */
final class NativeOilPathHook {
    private static final String PATH_BRIDGE = NativeOilPathBridge.class.getName().replace('.', '/');

    private NativeOilPathHook() { }

    static DynamicType.Builder<?> visitor(DynamicType.Builder<?> builder) {
        return builder.visit(new AsmVisitorWrapper.ForDeclaredMethods()
                .method(named("getPathTypeFromState").and(takesArguments(2)), (type, method, visitor, context, pool, writer, reader) ->
                        new MethodVisitor(Opcodes.ASM9, visitor) {
                            boolean capture;
                            boolean land;
                            boolean water;
                            int state = -1;
                            int loads;
                            int lands;
                            int waters;

                            @Override
                            public void visitVarInsn(int opcode, int variable) {
                                super.visitVarInsn(opcode, variable);
                                if (this.capture && opcode == Opcodes.ASTORE) {
                                    this.capture = false;
                                    this.state = variable;
                                    this.loads++;
                                }
                            }

                            @Override
                            public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
                                super.visitFieldInsn(opcode, owner, name, descriptor);
                                if (opcode == Opcodes.GETSTATIC && "net/minecraft/world/level/pathfinder/PathComputationType".equals(owner)) {
                                    this.land = "LAND".equals(name);
                                }
                                if (opcode == Opcodes.GETSTATIC && "net/minecraft/tags/FluidTags".equals(owner)) {
                                    this.water = "WATER".equals(name);
                                }
                            }

                            @Override
                            public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
                                super.visitMethodInsn(opcode, owner, name, desc, itf);
                                if (("getBlockStateIfLoaded".equals(name) || "getBlockState".equals(name))
                                        && "(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;".equals(desc)) {
                                    this.capture = true;
                                }
                                boolean wrap = false;
                                if (this.land && "isPathfindable".equals(name)
                                        && "(Lnet/minecraft/world/level/pathfinder/PathComputationType;)Z".equals(desc)) {
                                    this.lands++;
                                    this.land = false;
                                    wrap = true;
                                }
                                if (this.water && "net/minecraft/world/level/material/FluidState".equals(owner)
                                        && "is".equals(name) && "(Lnet/minecraft/tags/TagKey;)Z".equals(desc)) {
                                    this.waters++;
                                    this.water = false;
                                    wrap = true;
                                }
                                if (wrap) {
                                    if (this.state < 0) {
                                        throw new IllegalStateException("Native path state not captured");
                                    }
                                    super.visitVarInsn(Opcodes.ALOAD, this.state);
                                    super.visitMethodInsn(Opcodes.INVOKESTATIC, PATH_BRIDGE, "allows", "(ZLjava/lang/Object;)Z", false);
                                }
                            }

                            @Override
                            public void visitEnd() {
                                if (this.loads < 1 || this.lands != 1 || this.waters != 1) {
                                    throw new IllegalStateException("Native path layout changed: " + this.loads + "/" + this.lands + "/" + this.waters);
                                }
                                super.visitEnd();
                            }
                        })
                .writerFlags(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS)
                .readerFlags(ClassReader.EXPAND_FRAMES));
    }
}
