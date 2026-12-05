package ict.minesunshineone.grilling.worldgen;

import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.agent.ByteBuddyAgent;
import net.momirealms.craftengine.libraries.bytebuddy.agent.builder.*;
import net.momirealms.craftengine.libraries.bytebuddy.asm.*;
import net.momirealms.craftengine.libraries.bytebuddy.description.method.MethodDescription;
import net.momirealms.craftengine.libraries.bytebuddy.description.type.TypeDescription;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.*;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.Implementation;
import net.momirealms.craftengine.libraries.bytebuddy.jar.asm.*;
import net.momirealms.craftengine.libraries.bytebuddy.pool.TypePool;
import net.momirealms.craftengine.libraries.bytebuddy.utility.JavaModule;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.util.concurrent.atomic.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;
import java.util.function.Consumer;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.*;

/** Append the custom feature before the native decoration loop advances to the next step. */
public final class NativePepperDecoration implements AutoCloseable {
    static final String TARGET="net.minecraft.world.level.chunk.ChunkGenerator";
    static final String CE_TARGET="net.momirealms.craftengine.bukkit.nms.v26_3.worldgen.InjectedCustomChunkGenerator";
    static final String BRIDGE=PepperDecorationBridge.class.getName();
    private final Field handler,step;
    private final Instrumentation instrumentation;
    private final ResettableClassFileTransformer transformer;
    public NativePepperDecoration(ClassLoader pluginLoader,int stage,Consumer<Object[]> callback) {
        try {
            ClassLoader serverLoader=Class.forName(TARGET).getClassLoader();Class<?> bridge;
            Class.forName(CE_TARGET,true,net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine.class.getClassLoader());
            try {bridge=Class.forName(BRIDGE,false,serverLoader);}catch(ClassNotFoundException missing) {
                var locator=ict.minesunshineone.kaleidoscope.util.BridgeBytecode.locator(pluginLoader);
                bridge=new ByteBuddy().redefine(TypePool.Default.of(locator).describe(BRIDGE).resolve(),locator).make().load(serverLoader,ClassLoadingStrategy.Default.INJECTION).getLoaded();
            }
            bridge.getMethod("decorate",Object.class,Object.class,java.util.List.class,Object.class,Object.class,long.class,int.class);
            bridge.getMethod("begin");bridge.getMethod("capture",Object.class);bridge.getMethod("end");
            handler=bridge.getField("handler");step=bridge.getField("step");
            if(handler.get(null)!=null)throw new IllegalStateException("A Grilling decoration callback is already installed");
        } catch(ReflectiveOperationException error) {throw new IllegalStateException("Cannot inject pepper decoration bridge",error);}
        Instrumentation agent;try {agent=ByteBuddyAgent.getInstrumentation();}catch(IllegalStateException absent){agent=ByteBuddyAgent.install();}instrumentation=agent;
        var failure=new AtomicReference<Throwable>();Set<String> changed=ConcurrentHashMap.newKeySet();
        transformer=new AgentBuilder.Default().disableClassFormatChanges().with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
            .with(new AgentBuilder.Listener.Adapter(){
                @Override public void onError(String name,ClassLoader loader,JavaModule module,boolean loaded,Throwable error){failure.compareAndSet(null,error);}
                @Override public void onTransformation(TypeDescription type,ClassLoader loader,JavaModule module,boolean loaded,DynamicType dynamic){changed.add(type.getName());}
            }).type(namedOneOf(TARGET,CE_TARGET)).transform((builder,type,loader,module,domain)->type.getName().equals(TARGET)?visitor(builder):captureVisitor(builder)).installOn(agent);
        if(failure.get()!=null||!changed.containsAll(Set.of(TARGET,CE_TARGET))) {transformer.reset(agent,AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);throw new IllegalStateException("Native pepper decoration weaving failed: "+changed,failure.get());}
        try {step.setInt(null,stage);handler.set(null,callback);}catch(IllegalAccessException error){transformer.reset(agent,AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);throw new IllegalStateException(error);}
    }
    static DynamicType.Builder<?> visitor(DynamicType.Builder<?> builder) {
        return builder.visit(new AsmVisitorWrapper.ForDeclaredMethods().method(named("addVanillaDecorations").and(takesArguments(3)),new StageVisitor())
                .writerFlags(ClassWriter.COMPUTE_MAXS|ClassWriter.COMPUTE_FRAMES));
    }
    static DynamicType.Builder<?> captureVisitor(DynamicType.Builder<?> builder) {
        return builder.visit(Advice.to(CaptureAdvice.class).on(named("applyBiomeDecoration").and(takesArguments(3))))
                .visit(new AsmVisitorWrapper.ForDeclaredMethods().method(named("applyBiomeDecoration").and(takesArguments(3)),new CaptureVisitor())
                    .writerFlags(ClassWriter.COMPUTE_MAXS|ClassWriter.COMPUTE_FRAMES));
    }
    public static final class CaptureAdvice {
        @Advice.OnMethodEnter public static void enter(){PepperDecorationBridge.begin();}
        @Advice.OnMethodExit(onThrowable=Throwable.class) public static void exit(){PepperDecorationBridge.end();}
    }
    static final class CaptureVisitor implements AsmVisitorWrapper.ForDeclaredMethods.MethodVisitorWrapper {
        @Override public MethodVisitor wrap(TypeDescription type,MethodDescription method,MethodVisitor visitor,Implementation.Context context,TypePool pool,int writerFlags,int readerFlags) {
            return new MethodVisitor(Opcodes.ASM9,visitor){
                int captures,featureStages;
                @Override public void visitFieldInsn(int opcode,String owner,String name,String descriptor) {
                    if(opcode==Opcodes.GETSTATIC&&owner.equals("net/momirealms/craftengine/core/world/chunk/ChunkGenerationStage")&&name.equals("FEATURE"))featureStages++;
                    super.visitFieldInsn(opcode,owner,name,descriptor);
                }
                @Override public void visitMethodInsn(int opcode,String owner,String name,String descriptor,boolean isInterface) {
                    super.visitMethodInsn(opcode,owner,name,descriptor,isInterface);
                    if(owner.equals("net/momirealms/craftengine/bukkit/world/BukkitWorldManager")&&name.equals("handleChunkGenerate")) {
                        if(!descriptor.endsWith(")Ljava/lang/Runnable;"))throw new IllegalStateException("CE generation capture signature changed");
                        super.visitInsn(Opcodes.DUP);super.visitMethodInsn(Opcodes.INVOKESTATIC,BRIDGE.replace('.','/'),"capture","(Ljava/lang/Object;)V",false);captures++;
                    }
                }
                @Override public void visitEnd(){if(captures!=1||featureStages!=1)throw new IllegalStateException("CE feature capture layout changed: "+captures+"/"+featureStages);super.visitEnd();}
            };
        }
    }
    static final class StageVisitor implements AsmVisitorWrapper.ForDeclaredMethods.MethodVisitorWrapper {
        @Override public MethodVisitor wrap(TypeDescription type,MethodDescription method,MethodVisitor visitor,Implementation.Context context,TypePool pool,int writerFlags,int readerFlags) {
            if(!method.getParameters().get(0).getType().asErasure().getName().equals("net.minecraft.world.level.WorldGenLevel"))throw new IllegalStateException("Unexpected decoration world parameter");
            return new MethodVisitor(Opcodes.ASM9,visitor) {
                int origin=-1,features=-1,random=-1,placer=-1,seed=-1,stage=-1,lastVar=-1,lastOpcode=-1,hooks,seedCalls,featureFields,originCalls,randomConstructors,placerConstructors;
                boolean originStore,seedStore,featureCast,featuresStore,randomStore,placerStore;
                @Override public void visitFieldInsn(int opcode,String owner,String name,String descriptor) {
                    if(opcode==Opcodes.GETFIELD && owner.equals(TARGET.replace('.','/')) && name.equals("featuresPerStep") && descriptor.equals("Ljava/util/function/Supplier;")){featureCast=true;featureFields++;}
                    super.visitFieldInsn(opcode,owner,name,descriptor);
                }
                @Override public void visitTypeInsn(int opcode,String type) {
                    if(featureCast && opcode==Opcodes.CHECKCAST && type.equals("java/util/List")){featuresStore=true;featureCast=false;}
                    super.visitTypeInsn(opcode,type);
                }
                @Override public void visitVarInsn(int opcode,int variable) {
                    if(originStore && opcode==Opcodes.ASTORE){origin=variable;originStore=false;}
                    if(seedStore && opcode==Opcodes.LSTORE){seed=variable;seedStore=false;}
                    if(featuresStore && opcode==Opcodes.ASTORE){features=variable;featuresStore=false;}
                    if(randomStore && opcode==Opcodes.ASTORE){random=variable;randomStore=false;}
                    if(placerStore && opcode==Opcodes.ASTORE){placer=variable;placerStore=false;}
                    lastVar=variable;lastOpcode=opcode;super.visitVarInsn(opcode,variable);
                }
                @Override public void visitMethodInsn(int opcode,String owner,String name,String descriptor,boolean isInterface) {
                    if(owner.equals("net/minecraft/core/SectionPos") && name.equals("origin") && descriptor.equals("()Lnet/minecraft/core/BlockPos;")){originStore=true;originCalls++;}
                    if(owner.equals("net/minecraft/world/level/levelgen/WorldgenRandom")) {
                        if(name.equals("<init>") && descriptor.equals("(Lnet/minecraft/util/RandomSource;)V")){randomStore=true;randomConstructors++;}
                        if(name.equals("setDecorationSeed") && descriptor.equals("(JII)J") && seed<0)seedStore=true;
                        if(name.equals("setFeatureSeed") && descriptor.equals("(JII)V")) {
                            if(lastOpcode!=Opcodes.ILOAD || stage>=0 && stage!=lastVar)throw new IllegalStateException("Decoration step local changed");
                            stage=lastVar;seedCalls++;
                        }
                    }
                    if(owner.equals("net/minecraft/world/level/levelgen/placement/FeaturePlacer") && name.equals("<init>") && descriptor.equals("(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/chunk/ChunkGenerator;)V")){placerStore=true;placerConstructors++;}
                    super.visitMethodInsn(opcode,owner,name,descriptor,isInterface);
                }
                @Override public void visitIincInsn(int variable,int increment) {
                    if(variable==stage) {
                        if(increment!=1||origin<0||features<0||seed<0||random<0||placer<0)throw new IllegalStateException("Native decoration loop layout changed");
                        super.visitVarInsn(Opcodes.ALOAD,1);super.visitVarInsn(Opcodes.ALOAD,origin);super.visitVarInsn(Opcodes.ALOAD,features);
                        super.visitVarInsn(Opcodes.ALOAD,random);super.visitVarInsn(Opcodes.ALOAD,placer);super.visitVarInsn(Opcodes.LLOAD,seed);super.visitVarInsn(Opcodes.ILOAD,stage);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,BRIDGE.replace('.','/'),"decorate","(Ljava/lang/Object;Ljava/lang/Object;Ljava/util/List;Ljava/lang/Object;Ljava/lang/Object;JI)V",false);hooks++;
                    }
                    super.visitIincInsn(variable,increment);
                }
                @Override public void visitEnd() {
                    if(hooks!=1||seedCalls!=2||featureFields!=1||originCalls!=1||randomConstructors!=1||placerConstructors!=1)throw new IllegalStateException("Unexpected native decoration layout: "+hooks+"/"+seedCalls+"/"+featureFields+"/"+originCalls+"/"+randomConstructors+"/"+placerConstructors);
                    super.visitEnd();
                }
            };
        }
    }
    @Override public void close() {
        try {handler.set(null,null);step.setInt(null,-1);}catch(IllegalAccessException error){throw new IllegalStateException(error);}
        if(!transformer.reset(instrumentation,AgentBuilder.RedefinitionStrategy.RETRANSFORMATION))throw new IllegalStateException("Cannot restore native pepper decoration hook");
    }
}
