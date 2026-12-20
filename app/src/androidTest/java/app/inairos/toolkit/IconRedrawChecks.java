package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;

import java.util.Arrays;
import java.util.IdentityHashMap;

/** Detached views on the emulator. No window, helper startup, input or stored credentials. */
final class IconRedrawChecks {
    private static final class Probe extends Canvas {
        final IdentityHashMap<Path,Boolean> paths=new IdentityHashMap<>();
        int draws;
        Probe(Bitmap bitmap){super(bitmap);}
        @Override public void drawPath(Path path,Paint paint){
            paths.put(path,Boolean.TRUE);
            draws++;
            super.drawPath(path,paint);
        }
    }
    private static void check(boolean ok,String label){
        if(!ok)throw new AssertionError(label);
    }

    // Locate the existing anonymous view by its owning method, independent of javac numbering.
    // Its drawing uses the captured display context only. Never create or run the service.
    private static View restoreButton(Context c) throws Exception {
        Class<?> owner=PrivilegedUserService.class;
        for(int i=1;i<=64;i++){
            Class<?> type;
            try{type=Class.forName(owner.getName()+"$"+i,false,owner.getClassLoader());}
            catch(ClassNotFoundException missing){continue;}
            if(type.getSuperclass()!=View.class)continue;
            var method=type.getEnclosingMethod();
            if(method==null || !method.getName().equals("displayNativeTrackpad"))continue;
            var init=type.getDeclaredConstructor(owner,Context.class,Context.class);
            init.setAccessible(true);
            return (View)init.newInstance(null,c,c);
        }
        throw new AssertionError("Restore view not found");
    }
    private static int[] render(View icon,int base,Probe probe,Bitmap image){
        int[] hashes=new int[6],pixels=new int[image.getWidth()*image.getHeight()];
        int[] sizes={base,base,base+13,base+13,base,base};
        for(int i=0;i<sizes.length;i++){
            int w=sizes[i],h=i==2||i==3?w+5:w;
            icon.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
            icon.layout(0,0,w,h);
            icon.setPressed(i==1 || i==3);
            icon.setHovered(i==4);
            for(int j=0;j<16;j++){
                image.eraseColor(0);
                icon.draw(probe);
                image.getPixels(pixels,0,image.getWidth(),0,0,image.getWidth(),image.getHeight());
                int hash=Arrays.hashCode(pixels);
                if(j==0)hashes[i]=hash;
                check(hash==hashes[i],"Unstable icon pixels");
            }
        }
        check(hashes[0]==hashes[5] && hashes[0]!=hashes[2],"Icon did not resize and return");
        check(probe.draws==96,"Expected one path per draw");
        return hashes;
    }
    void run(Context base,Bundle result) throws Exception{
        Context c=PodUi.podBitmapContext(base);
        Bitmap image=Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888);
        try{
            EditText input=new EditText(c);
            SecretField field=new SecretField(input);
            View eye=field.getChildAt(1),bubble=restoreButton(c);
            Probe first=new Probe(image),second=new Probe(image);
            int[] eyePixels=render(eye,48,first,image);
            int[] restorePixels=render(bubble,58,second,image);
            check(eyePixels[0]!=eyePixels[1] && eyePixels[0]!=eyePixels[4],"Eye states");
            check(input.getTransformationMethod()==CredentialDisplay.MASK,"Mask changed");
            result.putString("iconPaths",first.paths.size()+","+second.paths.size());
            result.putString("iconPixels",Arrays.toString(eyePixels)+","+Arrays.toString(restorePixels));
            check(first.paths.size()==1 && second.paths.size()==1,"Paths recreated on redraw");
            // Sharing a mutable path across view instances or displays is unsafe.
            Probe others=new Probe(image);
            new SecretField(new EditText(c)).getChildAt(1).draw(others);
            restoreButton(c).draw(others);
            check(others.paths.size()==2,"Shared icons");
            for(Path path:others.paths.keySet())
                check(!first.paths.containsKey(path)&&!second.paths.containsKey(path),"Shared view path");
        }finally{image.recycle();}
    }
}
