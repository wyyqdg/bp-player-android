package com.yamada.embypocket;

/** Bounded geometry for a top-anchored, downward-expanding liquid-glass switcher. */
final class ServerSwitcherGeometry {
    private ServerSwitcherGeometry(){}
    static final class Box {
        final int left,top,width,height;
        Box(int l,int t,int w,int h){left=l;top=t;width=w;height=h;}
    }
    /** A remembered top-left expressed inside the movable safe area, each axis 0..1. */
    static final class Spot {
        final float x,y;
        Spot(float x,float y){this.x=x;this.y=y;}
    }
    /** The safe rectangle after the same gutters boundsBelow() applies around the panel. */
    private static final class Area {
        final int minLeft,minTop,maxLeft,maxTop;
        Area(int l,int t,int r,int b){minLeft=l;minTop=t;maxLeft=r;maxTop=b;}
    }
    private static Area area(int screenWidth,int screenHeight,int safeLeft,int safeTop,int safeRight,int safeBottom,float d){
        int sw=Math.max(1,screenWidth),sh=Math.max(1,screenHeight);
        int safeL=Math.min(Math.max(0,safeLeft),sw-1);
        int safeR=Math.max(safeL+1,sw-Math.min(Math.max(0,safeRight),sw-safeL-1));
        int edge=Math.min(Math.round(8*d),Math.max(0,(safeR-safeL-1)/2));
        int safeStart=Math.min(Math.max(0,safeTop),sh-1);
        int safeEnd=Math.max(safeStart+1,sh-Math.min(Math.max(0,safeBottom),sh-safeStart-1));
        int edgeY=Math.min(Math.round(8*d),Math.max(0,(safeEnd-safeStart-1)/2));
        return new Area(safeL+edge,safeStart+edgeY,safeR-edge,safeEnd-edgeY);
    }
    /** Remember where a live box sits so a later window can restore the same relative spot. */
    static Spot spot(Box box,int screenWidth,int screenHeight,int safeLeft,int safeTop,int safeRight,int safeBottom,int density100){
        float d=Math.max(.5f,Math.min(5f,density100/100f));
        Area a=area(screenWidth,screenHeight,safeLeft,safeTop,safeRight,safeBottom,d);
        int w=Math.max(1,Math.min(box.width,Math.max(1,a.maxLeft-a.minLeft)));
        int h=Math.max(1,Math.min(box.height,Math.max(1,a.maxTop-a.minTop)));
        int spanX=Math.max(0,a.maxLeft-a.minLeft-w),spanY=Math.max(0,a.maxTop-a.minTop-h);
        float x=spanX>0?progress((box.left-a.minLeft)/(float)spanX):0f;
        float y=spanY>0?progress((box.top-a.minTop)/(float)spanY):0f;
        return new Spot(x,y);
    }
    /** Place a sized panel at a remembered relative spot, clamped to the current safe area. */
    static Box at(int screenWidth,int screenHeight,int safeLeft,int safeTop,int safeRight,int safeBottom,
                  int width,int height,float normX,float normY,int density100){
        float d=Math.max(.5f,Math.min(5f,density100/100f));
        Area a=area(screenWidth,screenHeight,safeLeft,safeTop,safeRight,safeBottom,d);
        int w=Math.max(1,Math.min(Math.max(1,a.maxLeft-a.minLeft),width));
        int h=Math.max(1,Math.min(Math.max(1,a.maxTop-a.minTop),height));
        int spanX=Math.max(0,a.maxLeft-a.minLeft-w),spanY=Math.max(0,a.maxTop-a.minTop-h);
        int left=a.minLeft+Math.round(progress(normX)*spanX);
        int top=a.minTop+Math.round(progress(normY)*spanY);
        return new Box(left,top,w,h);
    }
    static Box bounds(int screenWidth,int screenHeight,int safeTop,int safeBottom,int nameWidth,int count,boolean expanded,int density100){
        return bounds(screenWidth,screenHeight,safeTop,safeBottom,nameWidth,count,expanded,density100,286,44,48);
    }
    /** Explicit row metrics keep the television list readable without changing phone callers. */
    static Box bounds(int screenWidth,int screenHeight,int safeTop,int safeBottom,int nameWidth,int count,boolean expanded,int density100,
                      int expandedWidthDp,int headerHeightDp,int rowHeightDp){
        int sw=Math.max(1,screenWidth),sh=Math.max(1,screenHeight);
        float d=Math.max(.5f,Math.min(5f,density100/100f));
        int margin=Math.min(Math.round(18*d),Math.max(0,(sw-1)/2));
        int safeStart=Math.min(Math.max(0,safeTop),sh-1);
        int safeEnd=Math.max(safeStart+1,sh-Math.min(Math.max(0,safeBottom),sh-safeStart-1));
        int top=Math.min(safeStart+Math.round(12*d),safeEnd-1);
        int roomW=Math.max(1,sw-2*margin),roomH=Math.max(1,safeEnd-top-Math.min(Math.round(16*d),safeEnd-top-1));
        int width=expanded?Math.round(expandedWidthDp*d):Math.max(Math.round(96*d),(int)Math.min(Math.round(230*d),(long)Math.max(0,nameWidth)+Math.round(58*d)));
        // This unanchored overload remains the phone geometry path; preserve its historical
        // header and row sizing. TV callers use boundsBelow with live rail and inset bounds.
        int rows=Math.max(1,Math.min(5,count));
        int height=expanded?Math.round((headerHeightDp+rows*rowHeightDp+12)*d):Math.round(headerHeightDp*d);
        return new Box(margin,top,Math.min(roomW,Math.max(1,width)),Math.min(roomH,height));
    }
    /**
     * The same panel, hung directly under an anchor view instead of the screen's top-left.
     *
     * The television rail is a column of entries, so the switcher has to open beneath the
     * entry that was pressed; pinning it to the corner would leave the list floating far away
     * from the button the viewer just used. Anchored boxes also flip upwards when the list
     * would run off the bottom edge.
     */
    static Box boundsBelow(int anchorLeft,int anchorTop,int anchorWidth,int anchorHeight,
                           int screenWidth,int screenHeight,int safeTop,int safeBottom,
                           int nameWidth,int count,boolean expanded,int density100){
        return boundsBelow(anchorLeft,anchorTop,anchorWidth,anchorHeight,screenWidth,screenHeight,safeTop,safeBottom,
                nameWidth,count,expanded,density100,286,44,48);
    }
    static Box boundsBelow(int anchorLeft,int anchorTop,int anchorWidth,int anchorHeight,
                           int screenWidth,int screenHeight,int safeTop,int safeBottom,
                           int nameWidth,int count,boolean expanded,int density100,
                           int expandedWidthDp,int headerHeightDp,int rowHeightDp){
        return boundsBelow(anchorLeft,anchorTop,anchorWidth,anchorHeight,screenWidth,screenHeight,
                0,safeTop,0,safeBottom,nameWidth,count,expanded,density100,
                expandedWidthDp,headerHeightDp,rowHeightDp);
    }
    static Box boundsBelow(int anchorLeft,int anchorTop,int anchorWidth,int anchorHeight,
                           int screenWidth,int screenHeight,int safeLeft,int safeTop,int safeRight,int safeBottom,
                           int nameWidth,int count,boolean expanded,int density100,
                           int expandedWidthDp,int headerHeightDp,int rowHeightDp){
        int sw=Math.max(1,screenWidth),sh=Math.max(1,screenHeight);
        float d=Math.max(.5f,Math.min(5f,density100/100f));
        int safeL=Math.min(Math.max(0,safeLeft),sw-1);
        int safeR=Math.max(safeL+1,sw-Math.min(Math.max(0,safeRight),sw-safeL-1));
        int gap=Math.round(6*d),edge=Math.min(Math.round(8*d),Math.max(0,(safeR-safeL-1)/2));
        int safeStart=Math.min(Math.max(0,safeTop),sh-1);
        int safeEnd=Math.max(safeStart+1,sh-Math.min(Math.max(0,safeBottom),sh-safeStart-1));
        int edgeY=Math.min(Math.round(8*d),Math.max(0,(safeEnd-safeStart-1)/2));
        int minTop=safeStart+edgeY,maxBottom=safeEnd-edgeY;
        int availableW=Math.max(1,safeR-safeL-2*edge);
        int width=expanded?Math.round(expandedWidthDp*d)
                :Math.max(Math.max(1,anchorWidth),Math.max(Math.round(96*d),(int)Math.min(Math.round(230*d),(long)Math.max(0,nameWidth)+Math.round(58*d))));
        width=Math.max(1,Math.min(availableW,width));
        // Clamp position after sizing: an anchor near the right edge must move the panel left,
        // not squeeze its label column into the few pixels right of the anchor.
        int left=Math.max(safeL+edge,Math.min(anchorLeft,safeR-edge-width));
        int below=(int)Math.max(minTop,Math.min((long)maxBottom,(long)anchorTop+Math.max(0,anchorHeight)+gap));
        int above=(int)Math.max(minTop,Math.min((long)maxBottom,(long)anchorTop-gap));
        int belowRoom=maxBottom-below,aboveRoom=above-minTop;
        int wanted=fittedHeight(count,maxBottom-minTop,expanded,d,headerHeightDp,rowHeightDp);
        int top,height;
        if(wanted<=belowRoom){top=below;height=wanted;}
        else if(wanted<=aboveRoom){height=wanted;top=above-height;}
        else{
            int minimum=Math.round((headerHeightDp+rowHeightDp+8)*d);
            if(Math.max(belowRoom,aboveRoom)>=minimum){
                boolean down=belowRoom>=aboveRoom;
                height=fittedHeight(count,down?belowRoom:aboveRoom,expanded,d,headerHeightDp,rowHeightDp);
                top=down?below:above-height;
            }else{
                // A short window may not fit even one row on either side of its anchor.
                // Use the visible window height and retain scrolling instead of going off-screen.
                height=wanted;top=Math.max(minTop,Math.min(below,maxBottom-height));
            }
        }
        return new Box(left,top,width,Math.max(1,height));
    }

    /** One to five real rows; excess servers stay in the ScrollView. */
    private static int fittedHeight(int count,int room,boolean expanded,float d,int headerDp,int rowDp){
        int available=Math.max(1,room),header=Math.max(1,Math.round(headerDp*d));
        if(!expanded)return Math.min(available,header);
        int padding=Math.round(8*d),row=Math.max(1,Math.round(rowDp*d));
        int rows=Math.max(1,Math.min(5,count));
        int fit=(available-header-padding)/row;
        if(fit>0)rows=Math.min(rows,fit);
        return Math.min(available,header+rows*row+padding);
    }

    static float progress(float value){if(Float.isNaN(value))return 0f;return Math.max(0,Math.min(1,value));}
    static int mix(int from,int to,float value){double p=progress(value);return (int)Math.round(from+(to-(double)from)*p);}
}
