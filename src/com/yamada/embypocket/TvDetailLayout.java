package com.yamada.embypocket;

/** Pure pixel geometry for the ten-foot detail page; no Android calls, no theme state. */
final class TvDetailLayout {
    private TvDetailLayout(){}

    /**
     * A TV detail page uses most of the panel, capped in density-independent units so a 4K
     * panel does not stretch the synopsis into one unreadable line.
     */
    static int bodyWidth(int width,int height,float density){
        float d=Math.max(.1f,density);
        int w=Math.max(1,width);
        int cap=Math.round(1180f*d);
        return Math.max(1,Math.min(Math.round(w*.94f),cap));
    }

    /** Landscape hero: cinematic, but never so tall that the actions fall below the fold. */
    static int heroHeight(int width,int height,int insetTop,float density){
        int w=Math.max(1,width),h=Math.max(1,height);
        int top=Math.max(0,Math.min(insetTop,h/8));
        float d=Math.max(.1f,density);
        int floor=Math.round(300f*d);
        int ceiling=Math.round(560f*d);
        int wanted=Math.min(Math.round(h*.58f),Math.round(w*.42f)+top);
        return Math.max(1,Math.min(h,Math.max(floor,Math.min(ceiling,wanted))));
    }

    /** Left information column versus right action column, as integer weights. */
    static int infoWeight(){return 58;}
    static int actionWeight(){return 42;}

    /** Episode poster rail: wide enough to read from a couch, still leaving the page margin. */
    static int episodeRailWidth(int body,float density){
        float d=Math.max(.1f,density);
        int min=Math.round(200f*d),max=Math.round(360f*d);
        return Math.max(1,Math.min(body,Math.max(min,Math.min(max,Math.round(body*.34f)))));
    }
}
