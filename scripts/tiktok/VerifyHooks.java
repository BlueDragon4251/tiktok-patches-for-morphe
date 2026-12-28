// Check references from TikTok code to public BlueIT methods in the final, assembled APK.
// Run with java -cp morphe-desktop.jar scripts/tiktok/VerifyHooks.java app.apk
import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.*;
import com.android.tools.smali.dexlib2.iface.instruction.*;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import java.io.BufferedInputStream;
import java.lang.reflect.Modifier;
import java.util.*;
import java.util.zip.ZipFile;

class VerifyHooks {
    private static final String EXT = "Lapp/morphe/extension/";
    private static final String TIKTOK = EXT + "tiktok/";
    private static final Map<String, Integer> definitions = new HashMap<>();
    private static final Map<String, Integer> calls = new TreeMap<>();

    private static void verify(Method caller, Instruction instruction, MethodReference ref) {
        String key = ref.toString();
        Integer flags = definitions.get(key);
        if (flags == null || !Modifier.isPublic(flags)) {
            throw new IllegalStateException(caller + " calls missing or inaccessible " + ref);
        }
        boolean isStatic = instruction.getOpcode() == Opcode.INVOKE_STATIC ||
                instruction.getOpcode() == Opcode.INVOKE_STATIC_RANGE;
        int expected = isStatic ? 0 : 1;
        for (CharSequence type : ref.getParameterTypes()) {
            expected += "JD".indexOf(type.charAt(0)) >= 0 ? 2 : 1;
        }
        if (Modifier.isStatic(flags) != isStatic ||
                !(instruction instanceof VariableRegisterInstruction registers) ||
                registers.getRegisterCount() != expected) {
            throw new IllegalStateException(caller + " uses wrong invocation for " + ref);
        }
        calls.merge(key, 1, Integer::sum);
    }

    public static void main(String[] args) throws Exception {
        List<DexBackedDexFile> dex = new ArrayList<>();
        try (ZipFile apk = new ZipFile(args[0])) {
            for (var entry : Collections.list(apk.entries())) {
                if (!entry.getName().matches("classes[0-9]*\\.dex")) continue;
                try (var input = new BufferedInputStream(apk.getInputStream(entry))) {
                    dex.add(DexBackedDexFile.fromInputStream(null, input));
                }
            }
        }
        for (var file : dex) for (ClassDef cls : file.getClasses()) {
            if (!cls.getType().startsWith(TIKTOK)) continue;
            for (Method method : cls.getMethods()) {
                if (definitions.put(method.toString(), method.getAccessFlags()) != null)
                    throw new IllegalStateException("Duplicate extension method " + method);
            }
        }
        for (var file : dex) for (ClassDef cls : file.getClasses()) {
            if (cls.getType().startsWith(EXT)) continue;
            for (Method method : cls.getMethods()) {
                MethodImplementation body = method.getImplementation();
                if (body == null) continue;
                for (Instruction insn : body.getInstructions()) {
                    if (insn instanceof ReferenceInstruction ri &&
                            ri.getReference() instanceof MethodReference ref &&
                            ref.getDefiningClass().startsWith(TIKTOK)) {
                        verify(method, insn, ref);
                    }
                }
            }
        }
        if (calls.isEmpty()) throw new IllegalStateException("No BlueIT calls in the application");
        calls.forEach((name, count) -> System.out.println(count + "\t" + name));
        System.out.printf("HOOKS=PASS TARGETS=%d CALLS=%d%n", calls.size(),
                calls.values().stream().mapToInt(Integer::intValue).sum());
    }
}
