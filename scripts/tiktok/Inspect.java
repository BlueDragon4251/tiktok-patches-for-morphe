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
            if(t.matches(".*(SessionListBaseVH|EnterActivityCenterAction|BaseCommentCell|FollowFeedList|MainPageBusinessAssem|TakoAssem|HomepageViewPagerAssem|ProfileSidebarPageFragment|SidebarPageFragment|ProfilePageMenuFragment|I18nMyProfileFragment|AbstractSearchIntermediateFragmentNew|BaseChatRoomFragment);|LX/(03c3|03c8|18Kc);")){
                info(c);
                for(var m:c.getMethods()) {
                    if(t.endsWith("/BaseCommentCell;") && m.getParameterTypes().size()==1 && m.getReturnType().equals("V") && m.getImplementation()!=null){
                        for(var i:m.getImplementation().getInstructions()) if(i.getOpcode()==Opcode.IPUT_OBJECT && i instanceof ReferenceInstruction ref && ref.getReference().toString().contains("/Comment;")){dump(m);break;}
                    }
                    if(t.endsWith("/SessionListBaseVH;")||t.endsWith("/EnterActivityCenterAction;")||
                      t.equals("LX/18Kc;") && m.getName().equals("LIZ")||
                      t.endsWith("/MainPageBusinessAssem;") && m.getName().matches("sh|rc")||
                      t.endsWith("/TakoAssem;") && m.getParameterTypes().toString().equals("[Z]"))dump(m);
                }
            }
            for(var m:c.getMethods()){
                var params=m.getParameterTypes();
                if(m.getReturnType().endsWith("/FollowFeedList;")||params.size()==1 && params.get(0).toString().endsWith("/FollowFeedList;")){
                    System.out.println("FOLLOW "+m+" flags="+m.getAccessFlags());
                    if(m.getImplementation()!=null) for(var i:m.getImplementation().getInstructions()) if(i instanceof ReferenceInstruction ref &&
                     (ref.getReference().toString().contains("/FollowFeedList;->set")||ref.getReference().toString().contains("Aweme;->isAd")))System.out.println("  "+ref.getReference());
                }
                if(m.getImplementation()==null)continue;
                boolean bitmap=params.toString().contains("Landroid/graphics/Bitmap;")||t.contains("CommentPhoto");
                boolean dialogs=t.endsWith("/SecApiImpl;") && m.getName().contains("Captcha");
                if(bitmap||dialogs){
                    boolean draw=false, mark=false;
                    var strs=new ArrayList<String>();
                    for(var i:m.getImplementation().getInstructions()) if(i instanceof ReferenceInstruction ref){
                        if(ref.getReference().toString().contains("/Canvas;->drawBitmap(Landroid/graphics/Bitmap;FF"))draw=true;
                        if(ref.getReference() instanceof StringReference st){
                            if(st.getString().matches(".*(tiktok_logo|image/jpeg|is_pending|watermark|comment_photo|Captcha).*")){mark=true;strs.add(st.getString());}
                        }
                    }
                    if(draw&&mark || dialogs || strs.contains("[tiktok_logo]")){
                        System.out.println("MARK "+m+" "+strs);
                        dump(m);
                    }
                }
            }
        }
    }
}
