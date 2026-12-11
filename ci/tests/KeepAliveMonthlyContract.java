package com.yamada.embypocket;

import java.util.Arrays;
import java.util.List;
import java.util.TimeZone;

/** Offline contract for monthly accrual, allowed media and deterministic continuation. */
public final class KeepAliveMonthlyContract {
    private static int checks;
    private static void eq(Object expected,Object actual,String name){
        checks++;if(expected==null?actual!=null:!expected.equals(actual))
            throw new AssertionError(name+": expected "+expected+", got "+actual);
    }
    private static void yes(boolean value,String name){checks++;if(!value)throw new AssertionError(name);}
    public static void main(String[] args){
        TimeZone shanghai=TimeZone.getTimeZone("Asia/Shanghai");
        eq("2026-12",KeepAliveCalendar.monthKey(1796745600000L,shanghai),"device local month key");
        eq(0L,KeepAliveCalendar.resetForMonth("2026-11",8_000L,"2026-12"),"new month resets ledger");
        eq(8_000L,KeepAliveCalendar.resetForMonth("2026-12",8_000L,"2026-12"),"same month retains ledger");
        eq(1,KeepAliveCalendar.clampGoalHours(-4),"goal lower bound");
        eq(744,KeepAliveCalendar.clampGoalHours(900),"goal upper bound");
        eq(20,KeepAliveCalendar.DEFAULT_GOAL_HOURS,"default monthly goal");
        long first=KeepAliveCalendar.addProgress(0,1_234);
        long second=KeepAliveCalendar.addProgress(first,766);
        eq(2_000L,second,"position deltas accrue once");
        eq(2_000L,KeepAliveCalendar.addProgress(second,0),"duplicate/no delta does not add");
        eq(Long.MAX_VALUE,KeepAliveCalendar.addProgress(Long.MAX_VALUE-2,8),"overflow saturates");
        yes(!KeepAliveCalendar.goalReached(20*KeepAliveCalendar.HOUR_MS-1,20),"goal remains open below threshold");
        yes(KeepAliveCalendar.goalReached(20*KeepAliveCalendar.HOUR_MS,20),"goal closes at threshold");
        long monthStart=KeepAliveCalendar.nextMonthStart(1796745600000L,shanghai);
        eq("2027-01",KeepAliveCalendar.monthKey(monthStart,shanghai),"next natural month boundary");

        List<KeepAliveCalendar.Entry> media=Arrays.asList(
                new KeepAliveCalendar.Entry("m1","Movie",-1,-1),
                new KeepAliveCalendar.Entry("s1","Series",-1,-1),
                new KeepAliveCalendar.Entry("e1","Episode",1,1),
                new KeepAliveCalendar.Entry("folder","BoxSet",-1,-1),
                new KeepAliveCalendar.Entry("m2","Movie",-1,-1));
        eq(3,KeepAliveCalendar.playableOnly(media).size(),"only movies and episodes are eligible");
        eq("e1",KeepAliveCalendar.nextDifferent(media,"m1").id,"single-item continuation chooses another playable item");
        eq("m1",KeepAliveCalendar.nextDifferent(media,"m2").id,"movie/episode rotation wraps deterministically");
        eq(null,KeepAliveCalendar.nextDifferent(Arrays.asList(media.get(0)),"m1"),"no alternative is not reported as different");

        List<KeepAliveCalendar.Entry> episodes=Arrays.asList(
                new KeepAliveCalendar.Entry("late","Episode",2,2),
                new KeepAliveCalendar.Entry("same-b","Episode",1,2),
                new KeepAliveCalendar.Entry("ignored","Movie",1,1),
                new KeepAliveCalendar.Entry("early","Episode",1,1),
                new KeepAliveCalendar.Entry("same-a","Episode",1,2));
        eq("early",KeepAliveCalendar.nextEpisode(episodes,"missing").id,"series begins with lowest season/episode");
        eq("same-a",KeepAliveCalendar.nextEpisode(episodes,"early").id,"series follows episode number then stable id");
        eq("late",KeepAliveCalendar.nextEpisode(episodes,"same-b").id,"series advances across seasons");
        eq("early",KeepAliveCalendar.nextEpisode(episodes,"late").id,"series wraps after final episode");
        eq(KeepAliveSchedulePolicy.afterManualStop(9_000,1_000,3_600),9_000L,"manual interruption preserves future due time");
        eq(4_600L,KeepAliveSchedulePolicy.afterManualStop(1_000,1_000,3_600),"manual interruption defers overdue retry");
        System.out.println("KeepAlive monthly contract: "+checks+" checks passed");
    }
}
