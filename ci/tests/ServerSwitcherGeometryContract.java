package com.yamada.embypocket;

/** Host checks for movable TV popup bounds, density changes and normalized persistence. */
public final class ServerSwitcherGeometryContract {
    private static int checks;
    private static void check(boolean condition,String message){
        checks++;
        if(!condition)throw new AssertionError(message);
    }
    public static void main(String[] args){
        int[][] windows={{1920,1080,175},{1280,720,150},{960,540,150},{3840,2160,300},{480,270,200},{32,24,100}};
        for(int[] w:windows)for(int count:new int[]{0,1,2,5,12})for(int inset:new int[]{0,12}){
            ServerSwitcherGeometry.Box base=ServerSwitcherGeometry.boundsBelow(10,w[1]/3,160,70,w[0],w[1],inset,inset,inset,inset,400,count,true,w[2],232,48,50);
            check(base.width>0&&base.height>0&&base.left>=0&&base.top>=0&&base.left+base.width<=w[0]&&base.top+base.height<=w[1],"anchor escaped window");
            for(float x:new float[]{-1,0,.25f,1,2,Float.NaN})for(float y:new float[]{-1,0,.75f,1,2,Float.NaN}){
                ServerSwitcherGeometry.Box box=ServerSwitcherGeometry.at(w[0],w[1],inset,inset,inset,inset,base.width,base.height,x,y,w[2]);
                check(box.width>0&&box.height>0&&box.left>=0&&box.top>=0&&box.left+box.width<=w[0]&&box.top+box.height<=w[1],"moved panel escaped window");
                ServerSwitcherGeometry.Spot saved=ServerSwitcherGeometry.spot(box,w[0],w[1],inset,inset,inset,inset,w[2]);
                ServerSwitcherGeometry.Box restored=ServerSwitcherGeometry.at(w[0],w[1],inset,inset,inset,inset,box.width,box.height,saved.x,saved.y,w[2]);
                check(restored.left==box.left&&restored.top==box.top,"position round-trip drift");
            }
        }
        ServerSwitcherGeometry.Box one=ServerSwitcherGeometry.boundsBelow(0,200,280,98,1920,1080,0,0,0,0,400,1,true,175,232,48,50);
        check(one.width==406,"TV popup must be 232dp");
        check(one.height==186,"single server must not reserve extra rows");
        System.out.println("Server switcher geometry: "+checks+" checks passed");
    }
}
