// Read-only inspection of Android method signatures for the BlueIT port.
// Run with java -cp morphe-desktop.jar scripts/tiktok/Inspect.java candidate.apk
import com.android.tools.smali.dexlib2.*;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.*;
import com.android.tools.smali.dexlib2.iface.instruction.*;
import com.android.tools.smali.dexlib2.iface.reference.*;
import java.util.*;
import java.util.zip.*;
import java.io.*;
import java.util.regex.*;

class Inspect {
    static Pattern owners, methods;
    static final Map<String,ClassDef> classes = new TreeMap<>();
    static void dump(Method m) {
        var impl = m.getImplementation();
        System.out.println("M "+m+" registers="+(impl==null?0:impl.getRegisterCount())+" flags="+m.getAccessFlags());
        if (impl==null) return;
        int n=0;
        for(var i:impl.getInstructions()){
            if(i instanceof ReferenceInstruction ref && !(ref.getReference() instanceof StringReference)){
                var reg = i instanceof FiveRegisterInstruction a ? "v"+a.getRegisterC()+",v"+a.getRegisterD() :
                    i instanceof OneRegisterInstruction a ? "v"+a.getRegisterA() : "";
                System.out.println("  "+n+" "+i.getOpcode()+" "+reg+" "+ref.getReference());
            }
            n++;
        }
    }
    static void info(ClassDef c) {
        if(c==null)return;
        System.out.println("C "+c.getType()+" extends "+c.getSuperclass()+" "+c.getInterfaces());
        for(var f:c.getFields())System.out.println("F "+f);
        for(var m:c.getMethods())System.out.println("S "+m);
    }
    public static void main(String[] args) throws Exception {
        try(var z=new ZipFile(args[0])){
            for(var e:Collections.list(z.entries())){
                if(!e.getName().matches("classes[0-9]*\\.dex"))continue;
                try(var in=new BufferedInputStream(z.getInputStream(e))){
                    for(var c:DexBackedDexFile.fromInputStream(null,in).getClasses())classes.put(c.getType(),c);
                }
            }
        }
        System.out.println("Classes: "+classes.size());
        if(args.length>1){
            owners=Pattern.compile(args[1]);
            methods=Pattern.compile(args.length>2?args[2]:"^$");
            for(var c:classes.values())if(owners.matcher(c.getType()).find()){
                info(c);
                for(var m:c.getMethods())if(methods.matcher(m.getName()).find())dump(m);
            }
            return;
        }
        for(var c:classes.values()){
            String t=c.getType();
            boolean screen=false;
            if(t.matches("Lcom/ss/android/ugc/aweme/feed/panel/BaseListFragmentPanel;|LX/03cA;|Lnv4/m;|LX/0BvY;|LX/0Bms;|LX/05C4;|LX/0Bva;")) {
                info(c);
                for(var m:c.getMethods())if(m.getName().matches("getPlayerManager|getDuration|getCurrentPosition|seek"))dump(m);
            }
            if(t.endsWith("/StickerItem;") && t.contains("im/common")) info(c);
            if(t.endsWith("/SettingsComposeRvmpFragment;")) {
                for(var m:c.getMethods()) if(m.getImplementation()!=null) for(var i:m.getImplementation().getInstructions()){
                    if(i instanceof ReferenceInstruction ref && ref.getReference().toString().contains("Ljava/util/Comparator;Ljava/lang/Iterable;"))dump(m);
                }
            }
            boolean clear=t.endsWith("/ClearModePanelComponent;");
            boolean gesture=false, press=false, twice=false;
            int renderers=0;
            for(var m:c.getMethods()){
                String n=m.getName();
                if(n.equals("invokeSuspend") && m.getImplementation()!=null){
                    for(var i:m.getImplementation().getInstructions())if(i instanceof ReferenceInstruction ri && ri.getReference() instanceof MethodReference ref &&
                      ref.getReturnType().endsWith("/StickerItem;") && ref.getParameterTypes().toString().contains("/CommentStickerStruct;")){
                        dump(m);break;
                    }
                }
                if(m.getReturnType().endsWith("/SetSticker;") && m.getParameterTypes().toString().contains("/StickerItem;"))System.out.println("STICKER "+m);
                if(n.equals("onSingleTapConfirmed"))gesture=true;
                if(n.equals("onLongPress"))press=true;
                if(n.equals("onDoubleTap"))twice=true;
                if(n.equals("handleDoubleClick")||n.equals("popCaptchaV2")||n.equals("popCaptcha")||
                    (n.equals("execute")&&t.endsWith("/RiskControlService;"))||
                    (n.equals("onClearModeEvent")&&clear))System.out.println("B "+m);
                if(clear && n.equals("onClearModeEvent")){
                    for(var p:m.getParameterTypes())info(classes.get(p.toString()));
                    dump(m);
                }
                if(m.getParameterTypes().size()==4 && m.getParameterTypes().get(1).toString().equals("Ljava/util/List;") &&
                   m.getParameterTypes().get(3).toString().equals("I") && m.getReturnType().equals("V") &&
                   (n.equals("LIZ")||n.equals("LIZIZ")))renderers++;
                if(screen)dump(m);
                if(m.getReturnType().equals("I") && m.getParameterTypes().toString().equals("[I, I, Ljava/lang/String;, Z]"))
                    System.out.println("AB "+m);
            }
            if(renderers>=2)info(c);
            if(gesture && press && twice) {
                System.out.println("GESTURE "+t);
                for(var field:c.getFields()) if (field.getType().matches("LX/(05C4|09e2|09e4|1SVI|1Sin);")) {
                    info(c);
                    for(var g:c.getMethods()) if(g.getName().matches("onSingleTapConfirmed|onDoubleTap|onLongPress"))dump(g);
                    break;
                }
            }
            if(t.matches("LX/(0je4|1bGB|0Af0|03SM|03SU|0vZB|05C4|09e2|09e4|1SVI|1Sin);")){
                info(c);
                for(var m:c.getMethods())if(m.getName().matches("post|LIZJ") || t.equals("LX/0vZB;"))dump(m);
            }
            if(t.endsWith("/SecApiImpl;")||t.endsWith("/LiveHostUser;")||t.endsWith("/RiskControlService;")) {
                for(var m:c.getMethods())if(m.getName().matches("popCaptchaV2|popCaptcha|execute"))dump(m);
            }
        }
    }
}
