package app.inairos.toolkit;

import android.content.ComponentName;
import android.os.Binder;
import android.os.IBinder;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.List;

/** Own in-memory Binder fixture. No native tasks, controller, UI or settings accessed. */
final class PopupTaskReaderFixture {
    private static Object reply;
    private static int calls;
    public static final class Service {
        public Object getAllRootTaskInfosOnDisplay(int display) { calls++;return reply; }
        public Object getAllRootTaskInfos() {calls++;return reply;}
    }
    public static final class Gateway {
        public static Object getService() { return new Service(); }
    }
    public static final class Token {
        public IBinder binder = new Binder();
        public IBinder asBinder() { return binder; }
    }
    public static final class Task {
        public int displayId=25,taskId=40;
        public Object token=new Token(),topActivity=new ComponentName("example.synthetic","Example");
        public int[] childTaskIds={41};
    }
    private static void check(boolean value) { if(!value)throw new AssertionError("Task reader fixture failed"); }
    private static void status(NativePopupTask.ReadStatus expected) { check(NativePopupTaskReader.read(25).status()==expected); }
    static void run() throws ReflectiveOperationException {
        Field cache=NativePopupTaskReader.class.getDeclaredField("cached");cache.setAccessible(true);
        Object previous=cache.get(null);
        try {
            Class<?> readers=Class.forName("app.inairos.toolkit.NativePopupTaskReader$Readers");
            var constructor=readers.getDeclaredConstructor(java.lang.reflect.Method.class,
                    java.lang.reflect.Method.class,java.lang.reflect.Method.class);
            constructor.setAccessible(true);
            cache.set(null,constructor.newInstance(Gateway.class.getMethod("getService"),
                    Service.class.getMethod("getAllRootTaskInfosOnDisplay",int.class),Token.class.getMethod("asBinder")));
            Task task=new Task();reply=List.of(task);calls=0;
            var first=NativePopupTaskReader.read(25);status(NativePopupTask.ReadStatus.READY);
            check(NativePopupTask.same(first.identity(),NativePopupTaskReader.read(25).identity()));
            check(calls==3);
            int before=calls;check(NativePopupTaskReader.read(2).status()==NativePopupTask.ReadStatus.OUT_OF_SCOPE);
            check(calls==before);
            // Another screen of the same app in the same task is the same window; another app isn't.
            task.topActivity=new ComponentName("example.synthetic","Another");
            check(NativePopupTask.same(first.identity(),NativePopupTaskReader.read(25).identity()));
            task.topActivity=new ComponentName("example.other","Example");
            check(!NativePopupTask.same(first.identity(),NativePopupTaskReader.read(25).identity()));
            task.topActivity=new ComponentName("example.synthetic","Example");
            reply=null;status(NativePopupTask.ReadStatus.MALFORMED_RESULT);
            reply="synthetic-private-value";status(NativePopupTask.ReadStatus.MALFORMED_RESULT);
            reply=List.of();status(NativePopupTask.ReadStatus.NO_ROOT);
            reply=List.of(new Task(),new Task());status(NativePopupTask.ReadStatus.MULTIPLE_ROOTS);
            reply=java.util.Arrays.asList((Object)null);status(NativePopupTask.ReadStatus.INVALID_TASK);
            task=new Task();reply=List.of(task);task.displayId=26;status(NativePopupTask.ReadStatus.INVALID_TASK);
            task.displayId=25;task.topActivity=null;status(NativePopupTask.ReadStatus.INVALID_TASK);
            task.topActivity="not-a-component";status(NativePopupTask.ReadStatus.INVALID_TASK);
            task.topActivity=new ComponentName("example.synthetic","Example");
            task.childTaskIds=new int[]{41,41};status(NativePopupTask.ReadStatus.INVALID_TASK);
            task.childTaskIds=new int[]{-1};status(NativePopupTask.ReadStatus.INVALID_TASK);
            task.childTaskIds=null;status(NativePopupTask.ReadStatus.INVALID_TASK);
            task.childTaskIds=new int[]{41};task.token=null;status(NativePopupTask.ReadStatus.INVALID_TASK);
            Token dead=new Token();dead.binder=(IBinder)Proxy.newProxyInstance(IBinder.class.getClassLoader(),
                    new Class<?>[]{IBinder.class},(proxy,method,args)->{
                        if(method.getName().equals("isBinderAlive"))return false;
                        throw new AssertionError("Unexpected synthetic Binder method");
                    });
            task.token=dead;status(NativePopupTask.ReadStatus.INVALID_TASK);
            task.token=new Token();status(NativePopupTask.ReadStatus.READY);
        } finally {cache.set(null,previous);reply=null;}
    }

    static void scene() throws ReflectiveOperationException {
        Field cache=NativePopupTaskSceneReader.class.getDeclaredField("cached");cache.setAccessible(true);
        Object previous=cache.get(null);
        try {
            Class<?> readers=Class.forName("app.inairos.toolkit.NativePopupTaskSceneReader$Readers");
            var constructor=readers.getDeclaredConstructor(java.lang.reflect.Method.class,
                    java.lang.reflect.Method.class,java.lang.reflect.Method.class);constructor.setAccessible(true);
            cache.set(null,constructor.newInstance(Gateway.class.getMethod("getService"),
                    Service.class.getMethod("getAllRootTaskInfos"),Token.class.getMethod("asBinder")));
            Task task=new Task();reply=List.of(task);calls=0;
            var scene=NativePopupTaskSceneReader.read(java.util.Set.of(25,26));check(scene!=null&&calls==1);
            var observed=NativePopupTaskReader.decode(25,task,Token.class.getMethod("asBinder"));
            check(scene.compare(25,observed)==NativePopupTaskScene.Relation.UNCHANGED);
            check(scene.compare(26,observed)==NativePopupTaskScene.Relation.BASELINE_UNAVAILABLE);
            task.topActivity=new ComponentName("example.synthetic","Another");  // The same app's next screen
            check(scene.compare(25,NativePopupTaskReader.decode(25,task,Token.class.getMethod("asBinder")))
                    ==NativePopupTaskScene.Relation.UNCHANGED);
            task.topActivity=new ComponentName("example.other","Example");
            check(scene.compare(25,NativePopupTaskReader.decode(25,task,Token.class.getMethod("asBinder")))
                    ==NativePopupTaskScene.Relation.CHANGED);
            reply=List.of(new Task(),new Task());scene=NativePopupTaskSceneReader.read(java.util.Set.of(25));
            check(scene!=null&&scene.compare(25,observed)==NativePopupTaskScene.Relation.BASELINE_UNAVAILABLE);
            reply="synthetic-private-value";check(NativePopupTaskSceneReader.read(java.util.Set.of(25))==null);
            reply=List.of();scene=NativePopupTaskSceneReader.read(java.util.Set.of(25));
            check(scene!=null&&scene.compare(25,observed)==NativePopupTaskScene.Relation.BASELINE_UNAVAILABLE);
            var oversized=new java.util.HashSet<Integer>();for(int i=3;i<20;i++)oversized.add(i);
            int before=calls;check(NativePopupTaskSceneReader.read(oversized)==null&&calls==before);
            check(NativePopupTaskSceneReader.read(java.util.Set.of(2))==null&&calls==before);
        }finally{cache.set(null,previous);reply=null;}
    }
}
