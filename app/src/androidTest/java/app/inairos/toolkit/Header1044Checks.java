package app.inairos.toolkit;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;

final class Header1044Checks {
    static void checkBackgrounds(Context c){
        for(boolean selected:new boolean[]{false,true}){
            Drawable drawable=MainHeaderStyle.button(c,selected);
            for(int state:new int[]{0,android.R.attr.state_hovered,android.R.attr.state_focused,android.R.attr.state_pressed,-1}){
                drawable.setState(state<0?new int[]{}:state==0?new int[]{android.R.attr.state_enabled}
                        :new int[]{android.R.attr.state_enabled,state});
                Bitmap image=Bitmap.createBitmap(180,72,Bitmap.Config.ARGB_8888);
                try{
                    drawable.setBounds(0,0,180,72);drawable.draw(new Canvas(image));
                    int middle=image.getPixel(90,36);
                    if (Color.alpha(middle) != 255) throw new AssertionError("Wallpaper visible through header"
                            + " selected=" + selected + " state=" + state + " center=" + Integer.toHexString(middle)
                            + " drawable=" + drawable.getClass().getName() + " child=" + drawable.getCurrent().getBounds());
                    if(state==0){
                        int[] expected=selected?new int[]{14,36,60}:new int[]{35,42,47};
                        if(Math.abs(Color.red(middle)-expected[0])>1 || Math.abs(Color.green(middle)-expected[1])>1
                                || Math.abs(Color.blue(middle)-expected[2])>1 || image.getPixel(80,8)==image.getPixel(80,64))
                            throw new AssertionError("Header gradient differs from selected mockup");
                    }
                }finally{image.recycle();}
            }
        }
    }

    static void verify(Context c){
        checkBackgrounds(c);
        for(MainHeaderStyle.Finish finish:new MainHeaderStyle.Finish[]{MainHeaderStyle.Finish.STOP,MainHeaderStyle.Finish.START,
                MainHeaderStyle.Finish.STARTING}){
            android.view.View button=new android.view.View(c);MainHeaderStyle.apply(button,finish);
            Drawable original=button.getBackground();MainHeaderStyle.apply(button,finish);
            if(original!=button.getBackground())throw new AssertionError("Style recreated without a change");
            original.setState(new int[]{android.R.attr.state_enabled,android.R.attr.state_focused});
            Bitmap image=Bitmap.createBitmap(160,60,Bitmap.Config.ARGB_8888);
            try{
                original.setBounds(0,0,160,60);original.draw(new Canvas(image));
                if(Color.alpha(image.getPixel(80,30))!=255)throw new AssertionError("Service focus exposed wallpaper");
            }finally{image.recycle();}
        }
    }
}
