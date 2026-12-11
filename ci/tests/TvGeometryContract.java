package com.yamada.embypocket;

/** Host-side layout contract: every visible OSD region fits, bottom action groups never overlap. */
public final class TvGeometryContract {
    private static int checks;
    private static int failures;
    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) { failures++; System.err.println(message); }
    }
    public static void main(String[] args) {
        float[][] devices = {
            {1280,720,1}, {1280,720,1.5f}, {1280,720,2},
            {1920,1080,1.5f}, {1920,1080,1.75f}, {1920,1080,2},
            {1920,1080,3}, {3840,2160,4}, {960,540,1.5f}
        };
        for (float[] device : devices) {
            int w=(int)device[0], h=(int)device[1]; float density=device[2];
            for (int inset : new int[]{0,16,32}) {
                String label=w+"x"+h+" density="+density+" inset="+inset;
                PlayerOsdGeometry.Box[] boxes=new PlayerOsdGeometry.Box[8];
                for(int i=0;i<boxes.length;i++) {
                    PlayerOsdGeometry.Box box=PlayerOsdGeometry.tvBox(i,w,h,inset,inset,inset,inset,density);
                    boxes[i]=box;
                    check(box.x>=0 && box.y>=0 && box.w>0 && box.h>0 && box.x+box.w<=w && box.y+box.h<=h,
                            label+" box="+i+" outside viewport: "+box.x+","+box.y+","+box.w+","+box.h);
                }
                PlayerOsdGeometry.Box a=boxes[PlayerOsdGeometry.TRANSPORT], b=boxes[PlayerOsdGeometry.OPTIONS];
                boolean disjoint=a.x+a.w<=b.x || b.x+b.w<=a.x || a.y+a.h<=b.y || b.y+b.h<=a.y;
                check(disjoint,label+" transport/options overlap");
                check(boxes[PlayerOsdGeometry.TOP].y+boxes[PlayerOsdGeometry.TOP].h<=boxes[PlayerOsdGeometry.CAPTION].y,
                        label+" top/caption overlap");
                check(boxes[PlayerOsdGeometry.CAPTION].y+boxes[PlayerOsdGeometry.CAPTION].h<=boxes[PlayerOsdGeometry.SEEK].y,
                        label+" caption/seek overlap");
            }
        }
        System.out.println("TV OSD geometry: "+checks+" checks, "+failures+" failures");
        if(failures>0)System.exit(1);
    }
}
