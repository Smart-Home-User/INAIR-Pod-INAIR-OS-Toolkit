package app.inairos.toolkit;

import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.lsposed.hiddenapibypass.HiddenApiBypass;

/** One diagnostic query during preparation. No values logged, provider or policy change. */
final class NativePopupTaskSceneReader {
    private record Readers(Method service, Method all, Method binder) {}
    private static volatile Readers cached;
    private NativePopupTaskSceneReader() {}
    private static Method method(Class<?> owner,String name,boolean isStatic) throws Exception {
        for (Executable member : HiddenApiBypass.getDeclaredMethods(owner))
            if (member instanceof Method method && method.getDeclaringClass() == owner
                    && method.getName().equals(name) && method.getParameterCount() == 0
                    && Modifier.isStatic(method.getModifiers()) == isStatic) {
                method.setAccessible(true);return method;
            }
        throw new NoSuchMethodException("Fixed diagnostic getter unavailable");
    }
    private static Readers readers() throws Exception {
        Readers result=cached;
        if(result!=null)return result;
        synchronized(NativePopupTaskSceneReader.class) {
            result=cached;
            if(result==null) {
                result=new Readers(method(Class.forName("android.app.ActivityTaskManager"),"getService",true),
                        method(Class.forName("android.app.IActivityTaskManager"),"getAllRootTaskInfos",false),
                        method(Class.forName("android.window.WindowContainerToken"),"asBinder",false));
                cached=result;
            }
        }
        return result;
    }
    static NativePopupTaskScene read(Set<Integer> tracked) {
        if(tracked==null||tracked.size()>16||tracked.isEmpty()
                ||tracked.stream().anyMatch(id->id<3))return null;
        try {
            Readers readers=readers();
            Object service=readers.service().invoke(null);
            Object raw=service==null?null:readers.all().invoke(service);
            if(!(raw instanceof List<?> tasks)||tasks.size()>1024)return null;
            Map<Integer,NativePopupTask.Observation> observed=new HashMap<>();
            for(Object task:tasks) {
                if(task==null)return null;
                int display=task.getClass().getField("displayId").getInt(task);
                if(!tracked.contains(display))continue;
                if(observed.containsKey(display)) {
                    observed.put(display,new NativePopupTask.Observation(null,NativePopupTask.ReadStatus.MULTIPLE_ROOTS));
                } else observed.put(display,NativePopupTaskReader.decode(display,task,readers.binder()));
            }
            for(int display:tracked)observed.putIfAbsent(display,
                    new NativePopupTask.Observation(null,NativePopupTask.ReadStatus.NO_ROOT));
            return new NativePopupTaskScene(observed);
        } catch(Exception unavailable) {return null;}
    }
}
