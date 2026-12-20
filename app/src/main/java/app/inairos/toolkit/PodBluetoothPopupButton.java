package app.inairos.toolkit;

/** Detached Views cannot schedule framework performClick; this owns only the modal's button taps. */
final class PodBluetoothPopupButton {
    private boolean held,moved;
    private float startX,startY;
    boolean event(int action,float x,float y,float width,float height,float slop,boolean enabled){
        if(action==PodBluetoothUiTouch.DOWN){held=enabled;moved=false;startX=x;startY=y;return false;}
        if(!held)return false;
        if(action==PodBluetoothUiTouch.CANCEL||!enabled){held=false;return false;}
        if(Math.abs(x-startX)>slop||Math.abs(y-startY)>slop)moved=true;
        boolean inside=x>=0&&y>=0&&x<width&&y<height;
        if(action==PodBluetoothUiTouch.UP){held=false;return !moved&&inside;}
        return false;
    }
    boolean pressed(){return held&&!moved;}
}
