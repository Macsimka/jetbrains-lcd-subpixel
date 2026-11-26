package lcdfix;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.Opcode;
import java.lang.classfile.TypeKind;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.ProtectionDomain;
import java.util.Map;
import java.util.Set;

/**
 * -javaagent that makes Java2D LCD (subpixel) text honour the physical subpixel
 * order of the monitor a surface belongs to, regardless of the hint the app asked for.
 * <p>
 * Patch: at the end of sun.java2d.SunGraphics2D#checkFontInfo, before the FontInfo is returned,
 * {@code info.lcdRGBOrder = LcdOrder.rgbOrder(info.aaHint, info.lcdRGBOrder, this)}.
 * Glyph images (FreeType and GDI ClearType paths) are stored in spatial order, and the
 * blit loops / D3D shader swap R and B when lcdRGBOrder is false, so only this flag matters.
 */
public final class Agent {

    private static final String TARGET = "sun/java2d/SunGraphics2D";
    private static final String BRIDGE = "lcdfix.boot.LcdOrder";
    private static final ClassDesc CD_FONT_INFO = ClassDesc.of("sun.java2d.loops.FontInfo");
    private static final ClassDesc CD_BRIDGE = ClassDesc.of(BRIDGE);
    private static final MethodTypeDesc MTD_BRIDGE = MethodTypeDesc.of(
            ConstantDescs.CD_boolean, ConstantDescs.CD_int, ConstantDescs.CD_boolean, ConstantDescs.CD_Object);

    private static final String TARGET_JCOMPONENT = "javax/swing/JComponent";
    private static final MethodTypeDesc MTD_ENTER = MethodTypeDesc.of(ConstantDescs.CD_Object, ConstantDescs.CD_Object);
    private static final MethodTypeDesc MTD_EXIT = MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_Object);

    private Agent() {
    }

    /** Dynamic attach (e.g. from an IDE plugin via VirtualMachine.loadAgent): same install, classes get retransformed. */
    public static void agentmain(String args, Instrumentation inst) {
        premain(args, inst);
    }

    public static void premain(String args, Instrumentation inst) {
        try {
            // The injected getfield/putfield resolve lazily; if this JBR renamed them, every text draw
            // would throw. Verify up front and stay inert instead.
            Class<?> fontInfo = Class.forName("sun.java2d.loops.FontInfo", false, null);
            if (fontInfo.getField("aaHint").getType() != int.class
                    || fontInfo.getField("lcdRGBOrder").getType() != boolean.class) {
                throw new IllegalStateException("unexpected FontInfo field types");
            }
            Class<?> bridge = Class.forName(BRIDGE, true, null); // bootstrap loader via Boot-Class-Path
            bridge.getMethod("configure", String.class).invoke(null, args);
            if (!(Boolean) bridge.getMethod("markInstalled").invoke(null)) {
                log("lcdfix: already installed, reconfigured: " + bridge.getMethod("describe").invoke(null));
                return;
            }
            Module desktop = ModuleLayer.boot().findModule("java.desktop").orElseThrow();
            inst.redefineModule(desktop, Set.of(bridge.getModule()), Map.of(), Map.of(), Set.of(), Map.of());
            inst.addTransformer(new Transformer(), true);
            for (Class<?> c : inst.getAllLoadedClasses()) {
                if (c.getName().equals("sun.java2d.SunGraphics2D") || c.getName().equals("javax.swing.JComponent")) {
                    try {
                        inst.retransformClasses(c);
                    } catch (Throwable t) {
                        log("lcdfix: retransform of " + c.getName() + " failed: " + t);
                    }
                }
            }
            log("lcdfix: installed, " + bridge.getMethod("describe").invoke(null));
        } catch (Throwable t) {
            log("lcdfix: FAILED to install (IDE runs unpatched): " + stackTrace(t));
        }
    }

    /**
     * JComponent#paintToOffscreen: {@code prev = LcdOrder.enterPaint(this)} at entry,
     * {@code LcdOrder.exitPaint(prev)} before every return (an exception just leaves a stale target).
     */
    static byte[] patchJComponent(byte[] classBytes) {
        ClassFile cf = ClassFile.of();
        int[] rewritten = {0};
        CodeTransform perMethod = CodeTransform.ofStateful(() -> new CodeTransform() {
            private int prevSlot = -1;

            @Override
            public void atStart(java.lang.classfile.CodeBuilder cb) {
                prevSlot = cb.allocateLocal(TypeKind.REFERENCE);
                cb.aload(0);
                cb.invokestatic(CD_BRIDGE, "enterPaint", MTD_ENTER);
                cb.astore(prevSlot);
                rewritten[0]++;
            }

            @Override
            public void accept(java.lang.classfile.CodeBuilder cb, java.lang.classfile.CodeElement e) {
                if (e instanceof ReturnInstruction ret && ret.opcode() == Opcode.RETURN) {
                    cb.aload(prevSlot);
                    cb.invokestatic(CD_BRIDGE, "exitPaint", MTD_EXIT);
                }
                cb.with(e);
            }
        });
        byte[] out = cf.transformClass(cf.parse(classBytes),
                ClassTransform.transformingMethodBodies(
                        m -> m.methodName().equalsString("paintToOffscreen")
                                && m.methodTypeSymbol().returnType().equals(ConstantDescs.CD_void)
                                && (m.flags().flagsMask() & ClassFile.ACC_STATIC) == 0,
                        perMethod));
        if (rewritten[0] == 0) {
            throw new IllegalStateException("JComponent.paintToOffscreen not found");
        }
        return out;
    }

    static byte[] patch(byte[] classBytes) {
        ClassFile cf = ClassFile.of();
        int[] rewritten = {0};
        CodeTransform beforeReturn = (cb, element) -> {
            if (element instanceof ReturnInstruction ret && ret.opcode() == Opcode.ARETURN) {
                rewritten[0]++;
                int info = cb.allocateLocal(TypeKind.REFERENCE);
                cb.astore(info);
                cb.aload(info);                                       // target of putfield
                cb.aload(info);
                cb.getfield(CD_FONT_INFO, "aaHint", ConstantDescs.CD_int);
                cb.aload(info);
                cb.getfield(CD_FONT_INFO, "lcdRGBOrder", ConstantDescs.CD_boolean);
                cb.aload(0);                                          // this (SunGraphics2D)
                cb.invokestatic(CD_BRIDGE, "rgbOrder", MTD_BRIDGE);
                cb.putfield(CD_FONT_INFO, "lcdRGBOrder", ConstantDescs.CD_boolean);
                cb.aload(info);
            }
            cb.with(element);
        };
        byte[] out = cf.transformClass(cf.parse(classBytes),
                ClassTransform.transformingMethodBodies(
                        m -> m.methodName().equalsString("checkFontInfo")
                                && m.methodTypeSymbol().returnType().equals(CD_FONT_INFO),
                        beforeReturn));
        if (rewritten[0] == 0) {
            throw new IllegalStateException("SunGraphics2D.checkFontInfo return not found");
        }
        return out;
    }

    private static final class Transformer implements ClassFileTransformer {
        @Override
        public byte[] transform(Module module, ClassLoader loader, String className,
                                Class<?> redefined, ProtectionDomain pd, byte[] bytes) {
            // Always patch: on retransform the JVM hands us the original bytes again.
            boolean isG2d = TARGET.equals(className);
            if (!isG2d && !TARGET_JCOMPONENT.equals(className)) {
                return null;
            }
            try {
                byte[] out = isG2d ? patch(bytes) : patchJComponent(bytes);
                log("lcdfix: patched " + className);
                return out;
            } catch (Throwable t) {
                log("lcdfix: patch of " + className + " failed, left unpatched: " + stackTrace(t));
                return null;
            }
        }
    }

    private static void log(String msg) {
        System.err.println(msg);
        String file = System.getProperty("lcdfix.log");
        if (file == null || file.isBlank()) {
            return;
        }
        try {
            Files.writeString(Path.of(file), msg + System.lineSeparator(),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {
            // logging is best effort; stderr already has the message
        }
    }

    private static String stackTrace(Throwable t) {
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }
}
