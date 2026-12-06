package com.yamada.embypocket;

/** Bounded geometry for a top-anchored, downward-expanding liquid-glass switcher. */
final class ServerSwitcherGeometry {
    private ServerSwitcherGeometry(){}
    static final class Box {
        final int left,top,width,height;
        Box(int l,int t,int w,int h){left=l;top=t;width=w;height=h;}
    }
    static Box bounds(int screenWidth,int screenHeight,int safeTop,int safeBottom,int nameWidth,int count,boolean expanded,int density100){
        int sw=Math.max(1,screenWidth),sh=Math.max(1,screenHeight);
        float d=Math.max(.5f,Math.min(5f,density100/100f));
        int margin=Math.min(Math.round(18*d),Math.max(0,(sw-1)/2));
        int top=(int)Math.min((long)Math.max(0,safeTop)+Math.round(12*d),Math.max(0,sh-1));
        int roomW=Math.max(1,sw-2*margin),roomH=(int)Math.max(1L,(long)sh-top-Math.max(0,safeBottom)-Math.round(16*d));
        int width=expanded?Math.round(286*d):Math.max(Math.round(96*d),(int)Math.min(Math.round(230*d),(long)Math.max(0,nameWidth)+Math.round(58*d)));
        int rows=Math.max(1,Math.min(5,count));
        int height=expanded?Math.round((44+rows*48+12)*d):Math.round(44*d);
        return new Box(margin,top,Math.min(roomW,width),Math.min(roomH,height));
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
        int sw=Math.max(1,screenWidth),sh=Math.max(1,screenHeight);
        float d=Math.max(.5f,Math.min(5f,density100/100f));
        int gap=Math.round(8*d),edge=Math.round(8*d);
        int width=expanded?Math.round(286*d)
                :Math.max(Math.round(96*d),(int)Math.min(Math.round(230*d),(long)Math.max(0,nameWidth)+Math.round(58*d)));
        width=Math.max(width,Math.max(1,anchorWidth));
        int rows=Math.max(1,Math.min(5,count));
        int height=expanded?Math.round((44+rows*48+12)*d):Math.round(44*d);
        int roomW=Math.max(1,sw-Math.max(0,anchorLeft)-edge);
        width=Math.min(roomW,Math.min(Math.round(320*d),width));
        int left=Math.max(edge,Math.min(Math.max(0,anchorLeft),Math.max(0,sw-width-edge)));
        int maxBottom=Math.max(1,sh-Math.max(0,safeBottom)-edge);
        int top=Math.max(0,anchorTop)+Math.max(0,anchorHeight)+gap;
        if(top+height>maxBottom){
            int above=Math.max(0,anchorTop)-height-gap;
            top=above>=Math.max(0,safeTop)+gap?above:Math.max(Math.max(0,safeTop)+gap,maxBottom-height);
        }
        int roomH=Math.max(1,maxBottom-top);
        return new Box(left,Math.max(0,top),Math.max(1,width),Math.min(roomH,height));
    }

    static float progress(float value){if(Float.isNaN(value))return 0f;return Math.max(0,Math.min(1,value));}
    static int mix(int from,int to,float value){double p=progress(value);return (int)Math.round(from+(to-(double)from)*p);}
}
