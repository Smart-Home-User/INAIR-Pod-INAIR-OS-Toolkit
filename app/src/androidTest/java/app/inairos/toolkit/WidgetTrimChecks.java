package app.inairos.toolkit;

import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.SystemClock;
import java.util.Arrays;
import java.util.Random;

/** Exercise the actual bitmap paths with generated pixels only. */
final class WidgetTrimChecks {
    private int cases,unchanged,cropped,hash=1;

    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}

    private static int[] pattern(int w,int h,int kind){
        int[] colors=new int[w*h];
        if(kind==0)Arrays.fill(colors,0xff46749b);
        if(kind==1||kind==3){
            if(kind==3)Arrays.fill(colors,0x08ffffff);
            for(int y=h/10;y<h-h/10;y++)
                Arrays.fill(colors,y*w+w/8,(y+1)*w-w/8,kind==3?0x09ffffff:0xff5673cd);
        }else if(kind==2){
            colors[w/2]=colors[(h-1)*w+w/2]=0xff23b9dd;
            colors[(h/3)*w+w/9]=colors[(h*2/3)*w+w-1-w/7]=0x09ffffff;
        }else if(kind==5)Arrays.fill(colors,0x08ffffff);
        else if(kind==6)colors[h/2*w+w/2]=0x09ffffff;
        else if(kind==7)colors[w-1]=colors[(h-1)*w]=0xff134755;
        return colors;
    }

    private static Bitmap make(int[] input,int w,int h,int density){
        Bitmap bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        bitmap.setDensity(density);
        bitmap.setPixels(input,0,w,0,0,w,h);
        return bitmap;
    }

    private void verify(int[] input,int w,int h,int density){
        Bitmap original=make(input,w,h,density);
        // Read back after Android premultiplies low-alpha colors.
        original.getPixels(input,0,w,0,0,w,h);
        int left=w,right=-1,top=h,bottom=-1;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)if((input[y*w+x]>>>24)>8){
            left=Math.min(left,x);right=Math.max(right,x);
            top=Math.min(top,y);bottom=Math.max(bottom,y);
        }
        if(right<0){left=top=0;right=w-1;bottom=h-1;}
        Bitmap out=WidgetPreviewRenderer.trimmed(original);
        int width=right-left+1,height=bottom-top+1;
        boolean keep=width==w&&height==h;
        check((out==original)==keep&&original.isRecycled()!=keep&&!out.isRecycled(),"Bitmap ownership "+cases);
        check(out.getWidth()==width&&out.getHeight()==height&&out.getDensity()==density,"Crop geometry "+cases);
        int[] row=new int[width];
        hash=31*hash+width;hash=31*hash+height;hash=31*hash+density;
        for(int y=0;y<height;y++){
            out.getPixels(row,0,width,0,y,width,1);
            for(int x=0;x<width;x++)check(row[x]==input[(top+y)*w+left+x],"Crop pixels");
            hash=31*hash+Arrays.hashCode(row);
        }
        out.recycle();
        if(keep)unchanged++;else cropped++;
        cases++;
    }

    private long median(int kind){
        int w=512,h=320;
        int[] pixels=pattern(w,h,kind);
        long[] samples=new long[9];
        for(int i=-2;i<samples.length;i++){
            Bitmap bitmap=make(pixels,w,h,320);
            long start=SystemClock.elapsedRealtimeNanos();
            Bitmap result=WidgetPreviewRenderer.trimmed(bitmap);
            long end=SystemClock.elapsedRealtimeNanos();
            if(i>=0)samples[i]=end-start;
            result.recycle();
        }
        Arrays.sort(samples);
        return samples[samples.length/2];
    }

    void run(Bundle result){
        for(int[] dims:new int[][]{{1,1},{1,137},{139,1},{2,2},{5,7},{31,29},{144,84},{512,320}}){
            for(int kind=0;kind<8;kind++){
                verify(pattern(dims[0],dims[1],kind),dims[0],dims[1],new int[]{0,160,320,420}[kind%4]);
            }
        }
        Random random=new Random(1164);
        for(int i=0;i<128;i++){
            int w=1+random.nextInt(99),h=1+random.nextInt(137);
            int[] pixels=new int[w*h];
            for(int n=0;n<=i;n++)pixels[random.nextInt(pixels.length)]=random.nextBoolean()?0x08ffffff:0x09ffffff;
            verify(pixels,w,h,240);
        }
        result.putString("trimOutput",cases+","+unchanged+","+cropped+","+hash);
        result.putString("trimNanos",median(0)+","+median(1)+","+median(2)+","+median(3)+","+median(4));
    }
}
