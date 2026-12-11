package com.yamada.embypocket;

/** Reference screenshot anchors. Pure pixel geometry, independent of Android/theme/density. */
final class PlayerOsdGeometry {
    static final int TOP=0, CAPTION=1, SEEK=2, TRANSPORT=3, OPTIONS=4, LEFT=5, SPEED=6, UNLOCK=7;
    static final class Box {
        final int x,y,w,h;
        Box(int x,int y,int w,int h) { this.x=x;this.y=y;this.w=Math.max(1,w);this.h=Math.max(1,h); }
    }
    static float scale(int w,int h) { return Math.max(.1f,Math.min(w/864f,h/393f)); }

    /**
     * Ten-foot UI scale. Unlike {@link #scale(int,int)} this is expressed in density-independent
     * units, so a 1080p TV panel with density 1.5 and a 720p box with density 1.0 get the same
     * physical control size instead of one of them inheriting a phone-sized chrome.
     */
    static float tvScale(int w,int h,float density) {
        float d=Math.max(.1f,density);
        float wDp=Math.max(1f,w)/d, hDp=Math.max(1f,h)/d;
        return Math.max(.9f,Math.min(1.4f,Math.min(wDp/960f,hDp/540f)));
    }

    /**
     * TV chrome in dp. Every box is derived from one density and the live safe insets, so the
     * caption, seek row and transport never borrow a px-derived font multiplier.
     */
    static Box tvBox(int kind,int w,int h,int safeLeft,int safeTop,int safeRight,int safeBottom,float density) {
        float d=Math.max(.1f,density);
        int left=Math.max(safeLeft,Math.round(56*d));
        int right=Math.max(safeRight,Math.round(56*d));
        int usable=Math.max(1,w-left-right);
        int bottom=Math.max(1,h-safeBottom-Math.round(32*d));
        int top=Math.max(safeTop,Math.round(24*d));
        int bar=Math.round(56*d);
        // Bottom-left transport and bottom-right options share one row. Split the usable width
        // proportionally with an explicit gap so a narrow 720p box or a 3x density panel can
        // never make the two groups overlap; each keeps its preferred width when there is room.
        int groupGap=Math.max(1,Math.round(12*d));
        int half=Math.max(1,(usable-groupGap)/2);
        int transportW=Math.min(Math.round(360*d),half);
        int transportY=bottom-bar;
        int seekY=transportY-Math.round(72*d);
        int captionY=seekY-Math.round(48*d);
        // The two side function keys live in the open band between the top plate and the
        // caption/seek stack. Clamping their band (instead of centring the raw 152dp rail)
        // keeps them off the seek row on short or high-density panels, and the safe-inset
        // floor keeps a cutout from clipping their left edge.
        int sideGap=Math.max(1,Math.round(12*d));
        int railTop=top+Math.round(56*d)+sideGap;
        int railRoom=Math.max(1,captionY-sideGap-railTop);
        int railH=Math.max(1,Math.min(Math.round(152*d),railRoom));
        int railY=railTop+Math.max(0,(railRoom-railH)/2);
        int leftX=Math.max(safeLeft,left-Math.round(8*d));
        int speedW=Math.round(52*d);
        int speedX=Math.max(safeLeft,w-right-speedW);
        switch(kind) {
            case TOP: return new Box(left,top,usable,Math.round(56*d));
            case CAPTION: return new Box(left,captionY,usable,Math.round(32*d));
            case SEEK: return new Box(left,seekY,usable,Math.round(44*d));
            case TRANSPORT: return new Box(left,transportY,transportW,bar);
            case OPTIONS: {
                int width=Math.max(1,Math.min(Math.round(440*d),usable-groupGap-transportW));
                return new Box(w-right-width,transportY,width,bar);
            }
            case LEFT: return new Box(leftX,railY,Math.round(56*d),railH);
            case UNLOCK: {
                int lockH=Math.max(1,Math.min(Math.round(56*d),railRoom));
                return new Box(leftX,railTop+Math.max(0,(railRoom-lockH)/2),Math.round(56*d),lockH);
            }
            case SPEED: return new Box(speedX,railY,speedW,railH);
            default: return new Box(0,0,1,1);
        }
    }
    static Box box(int kind,int w,int h,int safeLeft,int safeTop,int safeRight,int safeBottom) {
        int left=Math.max(safeLeft,Math.round(w*.055f)), right=Math.max(safeRight,Math.round(w*.055f));
        int usable=Math.max(1,w-left-right);
        boolean wide=w>=h;
        float s=scale(w,h);
        int button=Math.round(44*s);
        int bottom=Math.min(h-safeBottom,Math.round(h*.957f));
        int rowY=wide?Math.round(h*.872f):bottom-button;
        int captionY=wide?Math.round(h*.683f):rowY-Math.round(82*s);
        int seekY=wide?Math.round(h*.779f):rowY-Math.round(43*s);
        int top=Math.max(safeTop,Math.round(8*s));
        switch(kind) {
            case TOP: return new Box(left,top,usable,Math.round(48*s));
            case CAPTION: return new Box(left,captionY,usable,Math.round(28*s));
            case SEEK: return new Box(left,seekY,usable,Math.round(32*s));
            case TRANSPORT: return new Box(left,rowY,Math.round(usable*(wide?.177f:.43f)),button);
            case OPTIONS: {
                int width=Math.round(usable*(wide?.259f:.51f));
                return new Box(w-right-width,rowY,width,button);
            }
            case LEFT: return new Box(left-Math.round(6*s),Math.round(h*.387f),Math.round(44*s),Math.round(h*(wide?.23f:.16f)));
            case UNLOCK: return new Box(left-Math.round(6*s),Math.round(h*.5f)-button/2,button,button);
            case SPEED: {
                int width=Math.round(44*s);
                int height=Math.round(128*s);
                return new Box(w-right-width,Math.round(h*.5f)-height/2,width,height);
            }
            default: return new Box(0,0,1,1);
        }
    }
}
