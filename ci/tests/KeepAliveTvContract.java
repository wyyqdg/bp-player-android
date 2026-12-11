package com.yamada.embypocket;

/** Host contract for KeepAlive TV dialog focus topology, safe bounds and stop retry scheduling. */
public final class KeepAliveTvContract {
    private static int checks;
    private static void eq(int expected,int actual,String name){
        checks++;
        if(expected!=actual)throw new AssertionError(name+": expected "+expected+", got "+actual);
    }
    private static void eqLong(long expected,long actual,String name){
        checks++;
        if(expected!=actual)throw new AssertionError(name+": expected "+expected+", got "+actual);
    }
    private static void yes(boolean value,String name){checks++;if(!value)throw new AssertionError(name);}
    public static void main(String[] args){
        int[][] rows={{1},{2},{3,4,5},{},{6,7},{8},{9,10},{},{11},{12},{13,14,15}};
        eq(2,KeepAliveTvLayout.target(rows,1,KeepAliveTvLayout.DOWN),"close down to enable");
        eq(1,KeepAliveTvLayout.target(rows,1,KeepAliveTvLayout.UP),"top boundary stays");
        eq(3,KeepAliveTvLayout.target(rows,4,KeepAliveTvLayout.LEFT),"cycle segment left");
        eq(5,KeepAliveTvLayout.target(rows,4,KeepAliveTvLayout.RIGHT),"cycle segment right");
        eq(3,KeepAliveTvLayout.target(rows,3,KeepAliveTvLayout.LEFT),"row left boundary stays");
        eq(2,KeepAliveTvLayout.target(rows,4,KeepAliveTvLayout.UP),"nearest column on prior row");
        eq(8,KeepAliveTvLayout.target(rows,7,KeepAliveTvLayout.DOWN),"duration down to network toggle");
        eq(9,KeepAliveTvLayout.target(rows,8,KeepAliveTvLayout.DOWN),"network down to item tools");
        eq(11,KeepAliveTvLayout.target(rows,9,KeepAliveTvLayout.DOWN),"picker tools down to probe");
        eq(12,KeepAliveTvLayout.target(rows,11,KeepAliveTvLayout.DOWN),"probe down to active interrupt");
        eq(14,KeepAliveTvLayout.target(rows,12,KeepAliveTvLayout.DOWN),"interrupt down to footer actions");
        eq(12,KeepAliveTvLayout.target(rows,14,KeepAliveTvLayout.UP),"footer up to interrupt");
        eq(14,KeepAliveTvLayout.target(rows,13,KeepAliveTvLayout.RIGHT),"footer horizontal neighbour");
        eq(13,KeepAliveTvLayout.target(rows,13,KeepAliveTvLayout.LEFT),"footer left boundary stays");
        eq(15,KeepAliveTvLayout.target(rows,15,KeepAliveTvLayout.DOWN),"bottom boundary stays");
        eq(9,KeepAliveTvLayout.target(rows,9,KeepAliveTvLayout.LEFT),"picker tool left boundary stays");
        eq(10,KeepAliveTvLayout.target(rows,9,KeepAliveTvLayout.RIGHT),"picker tool right neighbour");
        eqLong(123456L,KeepAliveSchedulePolicy.afterManualStop(123456L,100000L,3600000L),"future plan preserved");
        eqLong(3700000L,KeepAliveSchedulePolicy.afterManualStop(100000L,100000L,3600000L),"due plan deferred");
        eqLong(3700000L,KeepAliveSchedulePolicy.afterManualStop(0,100000L,3600000L),"absent plan deferred");
        int[] wide=KeepAliveTvLayout.bounds(1920,1080,1.75f,false);
        yes(wide[0]<=1920&&wide[1]<=1080&&wide[0]>0&&wide[1]>0,"1080p bounds fit");
        int[] shortWindow=KeepAliveTvLayout.bounds(1280,720,1.75f,false);
        yes(shortWindow[0]<=1280&&shortWindow[1]<=720&&shortWindow[0]>0&&shortWindow[1]>0,"720p bounds fit");
        int[] picker=KeepAliveTvLayout.bounds(1280,720,1.75f,true);
        yes(picker[0]<=1280&&picker[1]<=720&&picker[0]<=shortWindow[0]&&picker[1]<=shortWindow[1],"picker remains bounded no larger than main form");
        int[] tiny=KeepAliveTvLayout.bounds(96,64,2f,false);
        yes(tiny[0]>0&&tiny[1]>0&&tiny[0]<=96&&tiny[1]<=64,"tiny window remains bounded");
        System.out.println("KeepAlive TV contract: "+checks+" checks passed");
    }
}
